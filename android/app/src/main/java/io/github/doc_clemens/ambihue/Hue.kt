package io.github.doc_clemens.ambihue

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import org.bouncycastle.tls.BasicTlsPSKIdentity
import org.bouncycastle.tls.CipherSuite
import org.bouncycastle.tls.DTLSClientProtocol
import org.bouncycastle.tls.DTLSTransport
import org.bouncycastle.tls.PSKTlsClient
import org.bouncycastle.tls.ProtocolVersion
import org.bouncycastle.tls.UDPTransport
import org.bouncycastle.tls.crypto.impl.bc.BcTlsCrypto
import org.json.JSONArray
import org.json.JSONObject
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.URL
import java.security.SecureRandom
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection

/** Philips Hue bridge: discovery, pairing, CLIP v2 REST. */
class Hue(val ip: String, var appKey: String? = null) {

    data class Resp(val code: Int, val body: String, val applicationId: String? = null) {
        fun clipData(): JSONArray {
            require(code in 200..299) { "Hue HTTP $code" }
            val json = JSONObject(body)
            require(json.optJSONArray("errors")?.length() == 0) { "Hue rejected request" }
            return json.getJSONArray("data")
        }
    }

    data class StreamState(val status: String, val owner: String?) {
        val idle get() = status == "inactive"
        fun ownedBy(applicationId: String?) = status == "active" && !applicationId.isNullOrBlank() && owner == applicationId
    }

    fun streamState(id: String): StreamState {
        val data = req("GET", "/clip/v2/resource/entertainment_configuration/$id").clipData()
        val area = data.optJSONObject(0) ?: error("Hue area unavailable")
        require(area.optString("id") == id) { "Hue area changed" }
        return StreamState(area.optString("status"), area.optJSONObject("active_streamer")
            ?.takeIf { it.optString("rtype") == "auth_v1" }?.optString("rid"))
    }

    fun applicationId(): String? {
        val r = req("GET", "/auth/v1")
        return r.applicationId?.takeIf { r.code in 200..299 && it.isNotBlank() }
    }

    fun req(method: String, path: String, body: String? = null): Resp {
        val c = URL("https://$ip$path").openConnection() as HttpsURLConnection
        c.sslSocketFactory = Net.sslFactory
        c.hostnameVerifier = Net.anyHost
        c.connectTimeout = 4000; c.readTimeout = 4000
        c.requestMethod = method
        appKey?.let { c.setRequestProperty("hue-application-key", it) }
        if (body != null) {
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(body.toByteArray()) }
        }
        val code = c.responseCode
        val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
        return Resp(code, text, c.getHeaderField("hue-application-id"))
    }

    fun get(res: String): JSONArray =
        runCatching { JSONObject(req("GET", "/clip/v2/resource/$res").body).optJSONArray("data") }.getOrNull() ?: JSONArray()

    fun put(res: String, body: JSONObject) = req("PUT", "/clip/v2/resource/$res", body.toString())

    /** One try at pairing; returns (username, clientkey) once the link button was pressed. */
    fun tryPair(): Pair<String, String>? {
        val r = req("POST", "/api", JSONObject().put("devicetype", "ambihue#tv").put("generateclientkey", true).toString())
        val ok = runCatching { JSONArray(r.body).getJSONObject(0).optJSONObject("success") }.getOrNull() ?: return null
        return ok.getString("username") to ok.getString("clientkey")
    }

    data class Area(val id: String, val name: String, val channels: JSONArray)

    fun areas(): List<Area> {
        val a = get("entertainment_configuration")
        return (0 until a.length()).map { a.getJSONObject(it) }.map {
            Area(it.getString("id"), it.getJSONObject("metadata").getString("name"), it.getJSONArray("channels"))
        }
    }

    /** channel_id -> light (device) name */
    fun channelNames(area: Area): Map<Int, String> {
        val ents = get("entertainment").let { a -> (0 until a.length()).associate { a.getJSONObject(it).let { e -> e.getString("id") to e } } }
        val devs = get("device").let { a -> (0 until a.length()).associate { a.getJSONObject(it).let { d -> d.getString("id") to d } } }
        val out = HashMap<Int, String>()
        for (i in 0 until area.channels.length()) {
            val ch = area.channels.getJSONObject(i)
            val members = ch.getJSONArray("members")
            if (members.length() == 0) continue
            val e = ents[members.getJSONObject(0).getJSONObject("service").getString("rid")] ?: continue
            val d = devs[e.getJSONObject("owner").getString("rid")] ?: continue
            out[ch.getInt("channel_id")] = d.getJSONObject("metadata").getString("name")
        }
        return out
    }

    /** Gradient lights in an area (light name -> CLIP light id) that accept 5 colour points via REST. */
    fun gradientLights(area: Area): Map<String, String> {
        val ids = lightIds(area)
        val devs = get("device").let { a -> (0 until a.length()).associate { a.getJSONObject(it).let { d -> d.getString("id") to d.getJSONObject("metadata").getString("name") } } }
        val lights = get("light")
        val out = HashMap<String, String>()
        for (i in 0 until lights.length()) {
            val l = lights.getJSONObject(i)
            if (l.getString("id") !in ids) continue
            if ((l.optJSONObject("gradient")?.optInt("points_capable", 0) ?: 0) < 5) continue
            val name = devs[l.getJSONObject("owner").getString("rid")] ?: continue
            out[name] = l.getString("id")
        }
        return out
    }

    /** light (device) name -> (model id, product name) for the lights of an area */
    fun lightProducts(area: Area): Map<String, Pair<String, String>> {
        val names = channelNames(area).values.toSet()
        val devs = get("device")
        val out = HashMap<String, Pair<String, String>>()
        for (i in 0 until devs.length()) {
            val d = devs.getJSONObject(i)
            val n = d.getJSONObject("metadata").getString("name")
            if (n !in names) continue
            val pd = d.optJSONObject("product_data") ?: continue
            out[n] = pd.optString("model_id") to pd.optString("product_name")
        }
        return out
    }

    // ------------------------------------------------------------------ snapshot / restore
    class Snapshot(val lights: Map<String, JSONObject>)

    /** Light ids (CLIP v2 "light" resources) that belong to the channels of an area. */
    fun lightIds(area: Area): Set<String> {
        val ents = get("entertainment").let { a -> (0 until a.length()).associate { a.getJSONObject(it).let { e -> e.getString("id") to e } } }
        val lights = get("light")
        val byOwner = (0 until lights.length()).associate { lights.getJSONObject(it).let { l -> l.getJSONObject("owner").getString("rid") to l.getString("id") } }
        val out = HashSet<String>()
        for (i in 0 until area.channels.length()) {
            val members = area.channels.getJSONObject(i).getJSONArray("members")
            for (m in 0 until members.length()) {
                val e = ents[members.getJSONObject(m).getJSONObject("service").getString("rid")] ?: continue
                byOwner[e.getJSONObject("owner").getString("rid")]?.let { out.add(it) }
            }
        }
        return out
    }

    /** Remember only the state of lights in the selected area. */
    fun snapshot(area: Area): Snapshot {
        val ids = lightIds(area)
        val states = HashMap<String, JSONObject>()
        val lights = get("light")
        for (i in 0 until lights.length()) {
            val l = lights.getJSONObject(i)
            if (l.getString("id") !in ids) continue
            val st = JSONObject().put("on", JSONObject().put("on", l.getJSONObject("on").getBoolean("on")))
            l.optJSONObject("dimming")?.let { st.put("dimming", JSONObject().put("brightness", it.getDouble("brightness"))) }
            val mirek = l.optJSONObject("color_temperature")?.opt("mirek")
            val mirekValid = l.optJSONObject("color_temperature")?.optBoolean("mirek_valid", false) == true
            if (mirek is Number && mirekValid) st.put("color_temperature", JSONObject().put("mirek", mirek))
            else l.optJSONObject("color")?.optJSONObject("xy")?.let { st.put("color", JSONObject().put("xy", it)) }
            l.optJSONObject("gradient")?.optJSONArray("points")?.takeIf { it.length() > 0 }?.let { st.put("gradient", JSONObject().put("points", it)) }
            states[l.getString("id")] = st
        }
        return Snapshot(states)
    }

    /** After streaming: write back the selected lights only. */
    fun restore(s: Snapshot) {
        Thread.sleep(300)
        // Scene recall can change lights outside the selected area; restore only saved light state.
        for ((id, st) in s.lights) {
            if (!st.getJSONObject("on").getBoolean("on")) { put("light/$id", JSONObject().put("on", JSONObject().put("on", false))); continue }
            put("light/$id", st)
        }
    }

    companion object {
        /** mDNS (_hue._tcp), falling back to the Hue cloud discovery endpoint. */
        fun discover(ctx: Context, timeoutMs: Long = 5000): String? {
            val wifi = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val lock = wifi.createMulticastLock("ambihue").apply { setReferenceCounted(false); acquire() }
            val nsd = ctx.getSystemService(Context.NSD_SERVICE) as NsdManager
            val latch = CountDownLatch(1)
            var found: String? = null
            val listener = object : NsdManager.DiscoveryListener {
                override fun onServiceFound(s: NsdServiceInfo) {
                    @Suppress("DEPRECATION")
                    nsd.resolveService(s, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(si: NsdServiceInfo, e: Int) {}
                        override fun onServiceResolved(si: NsdServiceInfo) {
                            @Suppress("DEPRECATION")
                            val h = si.host?.hostAddress
                            if (h != null && found == null) { found = h; latch.countDown() }
                        }
                    })
                }
                override fun onDiscoveryStarted(t: String) {}
                override fun onDiscoveryStopped(t: String) {}
                override fun onServiceLost(s: NsdServiceInfo) {}
                override fun onStartDiscoveryFailed(t: String, e: Int) { latch.countDown() }
                override fun onStopDiscoveryFailed(t: String, e: Int) {}
            }
            try {
                nsd.discoverServices("_hue._tcp", NsdManager.PROTOCOL_DNS_SD, listener)
                latch.await(timeoutMs, TimeUnit.MILLISECONDS)
                runCatching { nsd.stopServiceDiscovery(listener) }
            } finally {
                lock.release()
            }
            if (found != null) return found
            return runCatching {
                JSONArray(URL("https://discovery.meethue.com").readText()).getJSONObject(0).getString("internalipaddress")
            }.getOrNull()
        }
    }
}

/** Hue Entertainment streaming: DTLS 1.2 PSK (BouncyCastle) + HueStream v2 packets on UDP 2100. */
class HueStream(private val hue: Hue, private val area: Hue.Area, private val clientKeyHex: String) {
    private val areaId = area.id
    private var snapshot: Hue.Snapshot? = null
    private var dtls: DTLSTransport? = null
    private var socket: DatagramSocket? = null
    private var seq = 0
    private var claimed = false
    private var applicationId: String? = null

    fun start() {
        // Validate locally before requesting ownership. Never take over active/unknown areas.
        require(clientKeyHex.matches(Regex("[0-9a-fA-F]{32}"))) { "invalid Hue client key" }
        val appKey = requireNotNull(hue.appKey)
        val psk = clientKeyHex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        applicationId = runCatching { hue.applicationId() }.getOrNull()
        require(hue.streamState(areaId).idle) { "Hue area already active or status unknown" }
        snapshot = runCatching { hue.snapshot(area) }.getOrNull()
        require(hue.streamState(areaId).idle) { "Hue area already active or status unknown" }
        // Only a successful CLIP response establishes a claim. A lost/rejected response
        // does not authorize stopping an area; the bridge can release an abandoned claim.
        hue.put("entertainment_configuration/$areaId", JSONObject().put("action", "start")).clipData()
        claimed = true
        try {
            Thread.sleep(200)
            // Preserve the established DTLS identity for existing paired bridges.
            val crypto = BcTlsCrypto(SecureRandom())
            val client = object : PSKTlsClient(crypto, BasicTlsPSKIdentity(appKey, psk)) {
                override fun getSupportedVersions(): Array<ProtocolVersion> = ProtocolVersion.DTLSv12.only()
                override fun getSupportedCipherSuites(): IntArray = intArrayOf(CipherSuite.TLS_PSK_WITH_AES_128_GCM_SHA256)
            }
            var last: Exception? = null
            for (attempt in 0 until 4) {
                val s = DatagramSocket()
                try {
                    s.connect(InetAddress.getByName(hue.ip), 2100)
                    s.soTimeout = 5000
                    dtls = DTLSClientProtocol().connect(client, UDPTransport(s, 1400))
                    socket = s
                    return
                } catch (e: Exception) {
                    s.close()
                    if (e is InterruptedException || Thread.currentThread().isInterrupted) throw e
                    last = e
                    Thread.sleep(500L * (attempt + 1))
                }
            }
            throw last ?: IllegalStateException("DTLS handshake failed")
        } catch (e: Exception) {
            stop()
            throw e
        }
    }

    /** channels: id -> r,g,b in 0..1 */
    fun send(channels: Map<Int, FloatArray>) {
        val id = areaId.toByteArray()
        val buf = ByteArray(16 + id.size + 7 * channels.size)
        "HueStream".toByteArray().copyInto(buf, 0)
        buf[9] = 2; buf[10] = 0; buf[11] = (seq and 0xFF).toByte(); buf[12] = 0; buf[13] = 0; buf[14] = 0; buf[15] = 0
        id.copyInto(buf, 16)
        var o = 16 + id.size
        for ((cid, c) in channels) {
            buf[o++] = cid.toByte()
            for (v in c) {
                val x = (v.coerceIn(0f, 1f) * 65535).toInt()
                buf[o++] = (x shr 8).toByte(); buf[o++] = (x and 0xFF).toByte()
            }
        }
        seq++
        dtls?.send(buf, 0, buf.size)
    }

    fun stop() {
        // Idempotent. Verify active_streamer against our application ID before
        // issuing any stop request. Missing ownership/status fails closed.
        val interrupted = Thread.interrupted()
        try {
            val owned = claimed && runCatching { hue.streamState(areaId).ownedBy(applicationId) }.getOrDefault(false)
            val released = owned && runCatching {
                hue.put("entertainment_configuration/$areaId", JSONObject().put("action", "stop")).clipData()
                true
            }.getOrDefault(false)
            runCatching { dtls?.close() }
            runCatching { socket?.close() }
            dtls = null; socket = null
            if (released && runCatching { hue.streamState(areaId).idle }.getOrDefault(false)) {
                snapshot?.let { runCatching { hue.restore(it) } }
            }
        } finally {
            claimed = false
            snapshot = null
            if (interrupted) Thread.currentThread().interrupt()
        }
    }
}
