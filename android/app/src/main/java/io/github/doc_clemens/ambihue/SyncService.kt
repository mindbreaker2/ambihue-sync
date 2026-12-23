package io.github.doc_clemens.ambihue

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Background service: watches the TV and streams Ambilight colours to Hue
 * while Ambilight is on (or always, depending on the mode). Hands the lights back
 * to Hue when Ambilight / the screen goes off.
 */
class SyncService : Service(), SharedPreferences.OnSharedPreferenceChangeListener {

    private lateinit var prefs: Prefs
    private val running = AtomicBoolean(false)
    private val screenOn = AtomicBoolean(true)
    private var worker: Thread? = null
    private var web: WebConfig? = null
    private var homekit: HomeKitControl? = null
    private val homekitExecutor = java.util.concurrent.Executors.newSingleThreadScheduledExecutor()
    @Volatile private var configChanged = true

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            screenOn.set(i.action != Intent.ACTION_SCREEN_OFF)
            worker?.interrupt()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        prefs.register(this)
        startAsForeground()
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        screenOn.set(pm.isInteractive)
        registerReceiver(screenReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_SCREEN_OFF)
        })
        web = WebConfig(this, prefs).also { it.start() }
        homekit = HomeKitControl(applicationContext)
        homekitExecutor.scheduleWithFixedDelay({
            val control = homekit
            if (control != null && !HomeKitControl.started) control.start()
        }, 0, 15, java.util.concurrent.TimeUnit.SECONDS)
        running.set(true)
        worker = Thread(::loop, "ambihue-sync").also { workerRef = it; it.start() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        running.set(false)
        worker?.interrupt()
        runCatching { unregisterReceiver(screenReceiver) }
        prefs.unregister(this)
        web?.stop()
        homekitExecutor.execute { homekit?.stop(); homekit = null }
        homekitExecutor.shutdown()
        super.onDestroy()
    }

    override fun onSharedPreferenceChanged(p: SharedPreferences?, key: String?) {
        if (key == "mode") homekit?.changed()
        // Changing the room illustration must not interrupt playback or rebuild the mapper.
        if (key == Prefs.SOFA_PREF_KEY) return
        // Profiles are immutable per-frame snapshots, not mapper geometry.
        // Wake a waiting worker promptly, but do not rebuild or reset mapping.
        if (key == Prefs.PROFILES_PREF_KEY) { worker?.interrupt(); return }
        configChanged = true
        worker?.interrupt()
    }

    private fun startAsForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("sync", "Sync", NotificationManager.IMPORTANCE_MIN))
        val n = Notification.Builder(this, "sync")
            .setContentTitle(getString(R.string.app_name))
            .setSmallIcon(R.drawable.ic_launcher)
            .build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(1, n)
    }

    // ------------------------------------------------------------------ main loop
    private fun safeSyncError(error: Exception): String = when (error.message) {
        "No valid Ambilight frame", "Ambilight source unavailable", "Ambilight frame stale",
        "entertainment area not found", "TV not reachable", "Ambilight topology unavailable",
        "Hue area already active or status unknown", "invalid Hue client key", "DTLS handshake failed", "Hue rejected request" -> error.message!!
        else -> error.message?.takeIf { it.matches(Regex("(Hue|TV colours) HTTP [0-9]{3}")) } ?: "sync_error"
    }

    private fun sleep(ms: Long) = try { Thread.sleep(ms); true } catch (_: InterruptedException) { false }

    private fun loop() {
        while (running.get()) {
            try {
                if (!prefs.ready || prefs.mode == "off" || !screenOn.get()) { status.set(Status.IDLE); sleep(2000); continue }
                val tv = JointSpace(prefs.tvHost, prefs.tvUser, prefs.tvPass)
                if (prefs.mode == "ambilight") {
                    val enabled=ambilightState(tv)
                    val signal=enabled==null && runCatching { hasColourSignal(tv.readLayer("processed")) }.getOrDefault(false)
                    if (!canStartAmbilight(enabled,signal)) {
                        status.set(Status.WAITING)
                        lastError.set(if(enabled==null) "Ambilight state unknown. Try Always mode if enabled." else "")
                        sleep(1500); continue
                    }
                }
                streamSession(tv)
            } catch (e: Exception) {
                Log.w(TAG, "sync error: " + e.javaClass.simpleName)
                status.set(Status.ERROR); lastError.set(safeSyncError(e))
                diagnostics.updateAndGet { previous ->
                    if (previous.lastError == null) previous.copy(lastError = "sync_error",
                        lastErrorAtMs = SystemClock.elapsedRealtime()) else previous
                }
                sleep(5000)
            }
        }
    }

    /** Explicit OFF always blocks. Unknown can start only with a nonblack
     * processed compatibility signal, and does not end an owned fresh stream. */
    private fun ambilightState(tv: JointSpace): Boolean? =
        runCatching { tv.ambilightOn() }.getOrNull()

    /**
     * Where colours go: channels of normal lights via the entertainment stream (25/s), gradient strips via REST
     * with 5 points (~5/s). If an area holds only gradient strips no stream is started at all.
     */
    /** Gradient strips set to 5 points (default) go via REST; strips set to 3 stay in the fast stream. */
    /**
     * "precise": gradient strips get 5 colour points via the normal Hue API (finer, but slower and it shares the
     * Zigbee network with the stream). "fast" (default): everything through the entertainment stream (3 segments).
     */
    private fun restLights(capable: Map<String, String>) = if (prefs.stripMode == "precise") capable else emptyMap()

    private inner class Output(val hue: Hue, val area: Hue.Area, private val clientKey: String?) {
        val names = runCatching { hue.channelNames(area) }.getOrDefault(emptyMap())
        private val allIds = actualStreamChannels(area.channels)
        private val candidateGradients = runCatching { hue.gradientLights(area) }.getOrDefault(emptyMap())
        private val preciseIds = if (candidateGradients.isEmpty()) emptyMap() else runCatching {
            preciseRestChannels(area.channels, names, candidateGradients, hue.get("light"), hue.get("entertainment"))
        }.getOrDefault(emptyMap())
        val capable = candidateGradients.filterKeys { it in preciseIds }
            .also { hasGradient = it.isNotEmpty() }
        val gradients: Map<String, GradientDriver> = restLights(capable).mapValues { GradientDriver(hue, it.value) }
        fun outdated() = restLights(capable).keys != gradients.keys
        val streamIds: Set<Int> = allIds - gradients.keys.flatMap { preciseIds[it].orEmpty() }.toSet()
        private var stream: HueStream? = null
        private var snapshot: Hue.Snapshot? = null
        private val points = AtomicReference<Map<String, List<FloatArray>>>(emptyMap())
        private val alive = AtomicBoolean(true)
        private var restThread: Thread? = null

        fun start(metrics: DiagnosticsCollector) {
            if (streamIds.isNotEmpty()) {
                stream = HueStream(hue, area, requireNotNull(clientKey))
                stream!!.start()
            } else {
                require(hue.streamState(area.id).idle) { "Hue area already active or status unknown" }
                snapshot = runCatching { hue.snapshot(area) }.getOrNull()
            }
            if (gradients.isEmpty()) restRate.set(0f)
            if (gradients.isNotEmpty()) restThread = Thread {
                var sent = 0; var t = System.currentTimeMillis()
                while (alive.get()) {
                    val t0 = System.currentTimeMillis()
                    for ((n, d) in gradients) {
                        if (!alive.get()) break
                        points.get()[n]?.let {
                            val result = runCatching { d.send(it, (REST_INTERVAL_MS + 50).toInt()) }.getOrDefault(GradientResult.FAILED)
                            metrics.restResult(result, SystemClock.elapsedRealtime())
                            if (result == GradientResult.SENT) sent++
                        }
                    }
                    if (t0 - t > 5000) { restRate.set(sent * 1000f / (t0 - t) / gradients.size); sent = 0; t = t0 }
                    val wait = REST_INTERVAL_MS - (System.currentTimeMillis() - t0)
                    if (wait > 0) try { Thread.sleep(wait) } catch (_: InterruptedException) {}
                }
            }.apply { start() }
        }

        fun sendStream(c: Map<Int, FloatArray>): Map<Int, FloatArray>? {
            val current = stream ?: return null
            val sent = c.filterKeys { it in streamIds }
            current.send(sent)
            return sent
        }
        fun sendPoints(p: Map<String, List<FloatArray>>) = points.set(p)

        fun stop() {
            alive.set(false); restThread?.interrupt()
            // Wait for the in-flight, timeout-bounded REST request to finish
            // before restoring; interrupted preference changes must not skip cleanup.
            var interrupted = Thread.interrupted()
            while (restThread?.isAlive == true) {
                try { restThread?.join() } catch (_: InterruptedException) { interrupted = true }
            }
            try {
                stream?.stop()
                if (snapshot != null && runCatching { hue.streamState(area.id).idle }.getOrDefault(false)) {
                    snapshot?.let { runCatching { hue.restore(it) } }
                }
            } finally {
                if (interrupted) Thread.currentThread().interrupt()
            }
        }
    }

    /** Virtual channels at the 5 gradient points of each REST strip, so the normal Mapper can colour them. */
    private fun pointChannels(gradients: Set<String>, lights: org.json.JSONObject): Pair<org.json.JSONArray, Map<Int, Pair<String, Int>>> {
        val arr = org.json.JSONArray(); val ids = HashMap<Int, Pair<String, Int>>()
        var id = 1000
        for (n in gradients.sorted()) {
            val (uL, uR) = lights.optJSONObject(n)?.let { Mapper.stripExtent(it, prefs.tvWidthCm) } ?: (-1f to 1f)
            for (i in 0 until 5) {
                val u = uL + (uR - uL) * i / 4
                arr.put(org.json.JSONObject().put("channel_id", id).put("position",
                    org.json.JSONObject().put("x", u.coerceIn(-1f, 1f).toDouble()).put("y", 0.0).put("z", -1.15)))
                ids[id++] = n to i
            }
        }
        return arr to ids
    }

    private fun streamSession(tv: JointSpace) {
        diagnostics.set(DiagnosticSnapshot(selectedSource = prefs.syncProfile().source.name))
        val hue = Hue(prefs.bridgeIp!!, prefs.appKey)
        val clientKey = prefs.clientKey
        fun configured() = running.get() && screenOn.get() && prefs.ready && prefs.mode != "off" &&
            prefs.bridgeIp == hue.ip && prefs.appKey == hue.appKey && prefs.clientKey == clientKey &&
            prefs.tvHost == tv.host && prefs.tvUser == tv.user && prefs.tvPass == tv.pass
        val area = hue.areas().firstOrNull { it.id == prefs.areaId } ?: throw IllegalStateException("entertainment area not found")
        val out = Output(hue, area, clientKey)
        val names = out.names
        knownLights.set(names.values.distinct())
        val topo = tv.topology() ?: throw IllegalStateException("TV not reachable")
        val strips = runCatching { Strips.candidates(hue, area) }.getOrDefault(emptyList())
        // One strict read at session setup, never per frame. If bridge metadata
        // is unavailable or conflicts with the original routing, keep native geometry.
        val localMetadata = runCatching { PositionOverrides.metadata(hue, area) }.getOrNull()
        val positionMetadataKnown = localMetadata != null && localMetadata.names == names
        fun mappers(): Pair<Mapper, Pair<Mapper, Map<Int, Pair<String, Int>>>> {
            val lights = Strips.effective(prefs.lights, strips)
            val (pc, pids) = pointChannels(out.gradients.keys, lights)
            return Mapper(topo, area.channels, names, lights, prefs.tvWidthCm,
                overrides = prefs.positionOverrides(area.id),
                protectedNames = out.capable.keys + strips.map { it.name } + (localMetadata?.protectedNames ?: emptySet()),
                positionMetadataKnown = positionMetadataKnown,
                calibrations = prefs.lampCalibrations(area.id)) to
                (Mapper(topo, pc, emptyMap(), org.json.JSONObject(), prefs.tvWidthCm) to pids)
        }
        var (mapper, pm) = mappers()
        configChanged = false
        val smoother = Smoother()
        val pointSmoother = Smoother()
        val expected = expectedZones(topo)
        require(expected.isNotEmpty()) { "Ambilight topology unavailable" }
        val latest = AtomicReference<SourcedColourFrame?>(null)
        val active = AtomicBoolean(true)
        val startAt = SystemClock.elapsedRealtime()
        val metrics = DiagnosticsCollector(startAt)
        diagnostics.set(DiagnosticSnapshot(selectedSource = prefs.syncProfile().source.name))
        val publicationLock = Any()
        fun publish(nowMs: Long): Unit = synchronized(publicationLock) {
            if (active.get()) metrics.publish(nowMs)?.let { snapshot ->
                diagnostics.set(snapshot)
                fps.set(snapshot.receivedHz.toFloat())
            }
            Unit
        }

        // reader: newest TV colours, at most 25 reads/s (only GETs – never write to the TV)
        val reader = Thread {
            var lastCheck = 0L
            val policy = FrameSourcePolicy()
            while (active.get()) {
                val t0 = SystemClock.elapsedRealtime()
                val source = prefs.syncProfile().source
                metrics.selected(source)
                try {
                    val result = policy.read(source, t0) { requested ->
                        if (!active.get() || prefs.syncProfile().source != source) null
                        else runCatching {
                            tv.readLayer(requested.name.lowercase()).takeIf { it.keys.containsAll(expected) }
                        }.getOrNull().also { if (it == null) metrics.readFailed(SystemClock.elapsedRealtime()) }
                    }
                    if (!active.get()) break
                    val readAt = SystemClock.elapsedRealtime()
                    if (result != null && prefs.syncProfile().source == source) {
                        val (effective, cols) = result
                        val value = SourcedColourFrame(source, effective, ColourFrame(cols, readAt))
                        latest.set(value)
                        metrics.read(value, readAt - t0)
                    }
                    publish(readAt)
                    if (prefs.mode == "ambilight" && t0 - lastCheck > 1500) {
                        lastCheck = t0
                        if (!canContinueAmbilight(ambilightState(tv))) active.set(false)
                    }
                } catch (_: Exception) {
                    metrics.readFailed(SystemClock.elapsedRealtime())
                    publish(SystemClock.elapsedRealtime())
                    try { Thread.sleep(500) } catch (_: InterruptedException) {}
                }
                val wait = 40 - (SystemClock.elapsedRealtime() - t0)
                if (wait > 0) try { Thread.sleep(wait) } catch (_: InterruptedException) {}
            }
        }.apply { start() }

        try {
            while (configured() && active.get() && prefs.areaId == area.id &&
                latest.get()?.let { it.selection == prefs.syncProfile().source && it.frame.isFresh(SystemClock.elapsedRealtime()) } != true) {
                if (SystemClock.elapsedRealtime() - startAt >= 7000) {
                    metrics.sourceUnavailable(SystemClock.elapsedRealtime())
                    error("No valid Ambilight frame")
                }
                sleep(40)
            }
            if (!configured() || !active.get() || prefs.areaId != area.id) return
            Thread.interrupted()
            out.start(metrics)
            var lastSelection: FrameSource? = null
            var lastEffective: FrameSource? = null
            var sourceChangedAt = SystemClock.elapsedRealtime()
            var nextSendAt = sourceChangedAt
            while (configured() && active.get() && prefs.areaId == area.id) {
                val t0 = SystemClock.elapsedRealtime()
                if (t0 < nextSendAt) {
                    sleep(nextSendAt - t0)
                    continue
                }
                nextSendAt = t0 + 40
                if (configChanged) {
                    configChanged = false
                    if (prefs.areaId != area.id || out.outdated()) break
                    val m = mappers(); mapper = m.first; pm = m.second
                }
                Thread.interrupted() // clear interrupts from pref changes
                // One immutable profile for the entire output frame.
                val profile = prefs.syncProfile()
                metrics.selected(profile.source)
                if (profile.source != lastSelection) {
                    lastSelection = profile.source
                    lastEffective = null
                    sourceChangedAt = t0
                    smoother.reset()
                    pointSmoother.reset()
                    out.sendPoints(emptyMap())
                }
                val sourced = latest.get()
                if (sourced == null || sourced.selection != profile.source) {
                    if (t0 - sourceChangedAt > 2000) {
                        metrics.sourceUnavailable(t0)
                        error("Ambilight source unavailable")
                    }
                    publish(t0)
                    sleep(40)
                    continue
                }
                val frame = sourced.frame
                if (!frame.isFresh(SystemClock.elapsedRealtime())) {
                    metrics.sourceStale(SystemClock.elapsedRealtime())
                    error("Ambilight frame stale")
                }
                if (sourced.effective != lastEffective) {
                    lastEffective = sourced.effective
                    smoother.reset()
                    pointSmoother.reset()
                }
                val cols = frame.colours
                status.set(Status.SYNCING)
                lastError.set("")
                val mapped = mapper.map(cols)
                val tuned = smoother.step(mapped, profile.smoothingMs, profile.brightness, profile.saturation,
                    calibrations = mapper.calibrations)
                try {
                    out.sendStream(tuned)?.let { sent -> metrics.sendSucceeded(mapped.filterKeys { it in sent }, sent) }
                } catch (e: Exception) {
                    metrics.sendFailed(SystemClock.elapsedRealtime())
                    throw e
                }
                if (out.gradients.isNotEmpty()) {
                    val pc = pointSmoother.step(pm.first.map(cols), profile.smoothingMs, profile.brightness, profile.saturation)
                    val byLight = HashMap<String, Array<FloatArray>>()
                    for ((id, c) in pc) { val (n, i) = pm.second[id] ?: continue; byLight.getOrPut(n) { Array(5) { FloatArray(3) } }[i] = c }
                    val rev = prefs.lights
                    out.sendPoints(byLight.mapValues { (n, v) -> if (rev.optJSONObject(n)?.optBoolean("reverse") == true) v.reversed() else v.toList() })
                }
                publish(SystemClock.elapsedRealtime())
                val wait = 40 - (SystemClock.elapsedRealtime() - t0)
                if (wait > 0) try { Thread.sleep(wait) } catch (_: InterruptedException) {}
            }
        } finally {
            active.set(false)
            reader.interrupt()
            out.stop()
            synchronized(publicationLock) {
                fps.set(0f); restRate.set(0f)
                diagnostics.set(metrics.finish())
            }
            status.set(Status.IDLE)
        }
    }

    enum class Status { IDLE, WAITING, SYNCING, ERROR }

    companion object {
        /** Whether the entertainment area contains a gradient light strip (null until known). */
        @Volatile var hasGradient: Boolean? = null
        const val TAG = "AmbiHue"
        val status = AtomicReference(Status.IDLE)
        val lastError = AtomicReference("")
        val fps = AtomicReference(0f)
        internal val diagnostics = AtomicReference(DiagnosticSnapshot())
        /** REST updates per second per gradient strip */
        val restRate = AtomicReference(0f)
        /** Gradient REST updates: ~3/s per strip, low enough to leave the Zigbee network room for the stream. */
        const val REST_INTERVAL_MS = 330L
        val knownLights = AtomicReference<List<String>>(emptyList())

        @Volatile private var workerRef: Thread? = null
        /** Wake the main loop now instead of after its current pause. */
        fun poke() { workerRef?.interrupt() }

        fun start(ctx: Context) {
            val i = Intent(ctx, SyncService::class.java)
            ctx.startForegroundService(i)
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        runCatching { SyncService.start(c) } // HomeKit must remain available when sync is off.
    }
}

internal data class ColourFrame(val colours: Map<Zone, FloatArray>, val readAtMs: Long) {
    fun isFresh(nowMs: Long) = nowMs - readAtMs in 0..2000
}

internal fun expectedZones(topology: org.json.JSONObject): Set<Zone> =
    listOf("left", "top", "right", "bottom").flatMap { side ->
        (0 until topology.optInt(side).coerceIn(0, 1000)).map { side to it }
    }.toSet()
