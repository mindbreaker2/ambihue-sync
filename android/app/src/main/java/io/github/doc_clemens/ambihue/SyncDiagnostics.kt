package io.github.doc_clemens.ambihue

import org.json.JSONArray
import org.json.JSONObject

/** Source policy independent of Android and networking, so it can be tested with fixtures. */
/** AUTO compatibility: some Philips models return a structurally valid but
 * permanently black processed layer. Require sustained disagreement with a
 * valid non-black measured layer before using measured. Neither a real black
 * picture (both layers black) nor explicit PROCESSED is overridden. */
internal class FrameSourcePolicy {
    private var selected: FrameSource? = null
    private var fallbackUntilMs = 0L
    private var blackDisagreements = 0
    private var lastBlackProbeMs: Long? = null
    private var blackCompatibility = false

    fun read(source: FrameSource, nowMs: Long,
             readValid: (FrameSource) -> Map<Zone, FloatArray>?): Pair<FrameSource, Map<Zone, FloatArray>>? {
        if (selected != source) {
            selected = source; fallbackUntilMs = 0L; blackDisagreements = 0; lastBlackProbeMs=null;blackCompatibility=false
        }
        fun get(s: FrameSource) = readValid(s)?.let { s to it }
        if (source != FrameSource.AUTO) return get(source)
        if (nowMs < fallbackUntilMs) return get(FrameSource.MEASURED) ?: get(FrameSource.PROCESSED)
        val processed = get(FrameSource.PROCESSED)
        if (processed == null) {
            blackDisagreements=0;fallbackUntilMs = nowMs + 3000
            return get(FrameSource.MEASURED)
        }
        if (hasColourSignal(processed.second)) { blackDisagreements=0;blackCompatibility=false;lastBlackProbeMs=null; return processed }
        // A genuine dark scene should not double JointSpace traffic: compare
        // measured at most three times per second while black.
        if (!blackCompatibility && lastBlackProbeMs?.let { nowMs - it < 350 } == true) return processed
        lastBlackProbeMs=nowMs
        val measured = get(FrameSource.MEASURED)
        if (measured != null && hasColourSignal(measured.second)) {
            blackDisagreements++
            // Repeated disagreement, not one dark frame.
            if (blackCompatibility || blackDisagreements >= 3) {
                blackCompatibility=true;fallbackUntilMs=nowMs+3000;blackDisagreements=0
                return measured
            }
        } else blackDisagreements=0
        return processed
    }
}

internal fun hasColourSignal(colours: Map<Zone, FloatArray>) =
    colours.values.any { it.size==3 && it.all { c -> c.isFinite() && c in 0f..1f } && it.sum()>0.01f }

internal data class SourcedColourFrame(
    val selection: FrameSource,
    val effective: FrameSource,
    val frame: ColourFrame,
)

internal data class ZonePreview(val side: String, val index: Int, val rgb: List<Int>)
internal data class ChannelPreview(val channelId: Int, val rgb: List<Int>)

internal data class DiagnosticSnapshot(
    val selectedSource: String? = null,
    val effectiveSource: String? = null,
    val receivedHz: Double = 0.0,
    val changedHz: Double = 0.0,
    val sentHz: Double = 0.0,
    val validReads: Long = 0,
    val repeatedReads: Long = 0,
    val successfulSends: Long = 0,
    val failedReads: Long = 0,
    val failedSends: Long = 0,
    val restSuccessfulSends: Long = 0,
    val restFailedSends: Long = 0,
    val restSkippedSends: Long = 0,
    val lastError: String? = null,
    val lastErrorAtMs: Long? = null,
    val frameAgeMs: Long? = null,
    val readLatencyMs: Long? = null,
    val received: List<ZonePreview> = emptyList(),
    val mapped: List<ChannelPreview> = emptyList(),
    val sent: List<ChannelPreview> = emptyList(),
) {
    fun toJson(): JSONObject = JSONObject()
        .put("selectedSource", selectedSource ?: JSONObject.NULL)
        .put("effectiveSource", effectiveSource ?: JSONObject.NULL)
        .put("receivedHz", receivedHz).put("changedHz", changedHz).put("sentHz", sentHz)
        .put("validReads", validReads).put("repeatedReads", repeatedReads).put("successfulSends", successfulSends)
        .put("failedReads", failedReads).put("failedSends", failedSends)
        .put("restSuccessfulSends", restSuccessfulSends).put("restFailedSends", restFailedSends).put("restSkippedSends", restSkippedSends)
        .put("lastError", lastError ?: JSONObject.NULL).put("lastErrorAtMs", lastErrorAtMs ?: JSONObject.NULL)
        .put("frameAgeMs", frameAgeMs ?: JSONObject.NULL).put("readLatencyMs", readLatencyMs ?: JSONObject.NULL)
        .put("received", JSONArray(received.map { JSONObject().put("side", it.side).put("index", it.index).put("rgb", JSONArray(it.rgb)) }))
        .put("mapped", JSONArray(mapped.map { JSONObject().put("channelId", it.channelId).put("rgb", JSONArray(it.rgb)) }))
        .put("sent", JSONArray(sent.map { JSONObject().put("channelId", it.channelId).put("rgb", JSONArray(it.rgb)) }))
}

/** Bounded, session-local, synchronized metrics; only the publisher makes immutable previews. */
internal class DiagnosticsCollector(private val startedAtMs: Long) {
    private var windowStartMs = startedAtMs
    private var lastPublishMs = startedAtMs
    private var reads = 0
    private var changes = 0
    private var sends = 0
    private var validReads = 0L
    private var repeatedReads = 0L
    private var successfulSends = 0L
    private var failedReads = 0L
    private var failedSends = 0L
    private var restSuccessfulSends = 0L
    private var restFailedSends = 0L
    private var restSkippedSends = 0L
    private var selection: FrameSource? = null
    private var effective: FrameSource? = null
    private var lastFrameAt: Long? = null
    private var latencyMs: Long? = null
    private var colours: Map<Zone, FloatArray> = emptyMap()
    private var mapped: Map<Int, FloatArray> = emptyMap()
    private var sent: Map<Int, FloatArray> = emptyMap()
    private var lastError: String? = null
    private var lastErrorAt: Long? = null
    @Synchronized fun selected(source: FrameSource) {
        if (source == selection) return
        selection = source
        effective = null
        lastFrameAt = null
        latencyMs = null
        colours = emptyMap()
        mapped = emptyMap()
        sent = emptyMap()
    }
    @Synchronized fun read(value: SourcedColourFrame, latency: Long) {
        if (value.selection != selection) return
        val next = value.frame.colours
        if (effective != value.effective || next.size != colours.size ||
            next.any { (key, rgb) -> colours[key]?.contentEquals(rgb) != true }) changes++ else repeatedReads++
        reads++; validReads++
        effective = value.effective
        colours = next
        lastFrameAt = value.frame.readAtMs
        latencyMs = latency.coerceAtLeast(0)
    }
    @Synchronized fun readFailed(nowMs: Long) {
        failedReads++
        error("source_read_failed", nowMs)
    }
    @Synchronized fun sendSucceeded(mappedColours: Map<Int, FloatArray>, sentColours: Map<Int, FloatArray>) {
        sends++; successfulSends++
        mapped = mappedColours
        sent = sentColours
    }
    @Synchronized fun sendFailed(nowMs: Long) {
        failedSends++
        error("stream_send_failed", nowMs)
    }
    @Synchronized fun restResult(result: GradientResult, nowMs: Long) {
        when (result) {
            GradientResult.SENT -> restSuccessfulSends++
            GradientResult.SKIPPED -> restSkippedSends++
            GradientResult.FAILED -> { restFailedSends++; error("rest_send_failed", nowMs) }
        }
    }
    @Synchronized fun sourceUnavailable(nowMs: Long) = error("source_unavailable", nowMs)
    @Synchronized fun sourceStale(nowMs: Long) = error("source_stale", nowMs)
    private fun error(code: String, nowMs: Long) {
        lastError = code
        lastErrorAt = nowMs
    }
    @Synchronized fun finish(): DiagnosticSnapshot = DiagnosticSnapshot(
        selectedSource = selection?.name,
        validReads = validReads, repeatedReads = repeatedReads, successfulSends = successfulSends,
        failedReads = failedReads, failedSends = failedSends,
        restSuccessfulSends = restSuccessfulSends, restFailedSends = restFailedSends, restSkippedSends = restSkippedSends,
        lastError = lastError, lastErrorAtMs = lastErrorAt,
    )
    @Synchronized fun publish(nowMs: Long): DiagnosticSnapshot? {
        if (nowMs - lastPublishMs < 500) return null
        lastPublishMs = nowMs
        val span = (nowMs - windowStartMs).coerceAtLeast(1)
        fun rgb(c: FloatArray) = c.take(3).map { (it.coerceIn(0f, 1f) * 255f + .5f).toInt() }
        fun preview(v: Map<Int, FloatArray>) = v.entries.sortedBy { it.key }.take(256)
            .map { ChannelPreview(it.key, rgb(it.value)) }
        val state = DiagnosticSnapshot(
            selectedSource = selection?.name, effectiveSource = effective?.name,
            receivedHz = reads * 1000.0 / span, changedHz = changes * 1000.0 / span, sentHz = sends * 1000.0 / span,
            validReads = validReads, repeatedReads = repeatedReads, successfulSends = successfulSends,
            failedReads = failedReads, failedSends = failedSends,
        restSuccessfulSends = restSuccessfulSends, restFailedSends = restFailedSends, restSkippedSends = restSkippedSends,
            lastError = lastError, lastErrorAtMs = lastErrorAt,
            frameAgeMs = lastFrameAt?.let { (nowMs - it).coerceAtLeast(0) }, readLatencyMs = latencyMs,
            received = colours.entries.sortedWith(compareBy({ it.key.first }, { it.key.second })).take(256)
                .map { ZonePreview(it.key.first, it.key.second, rgb(it.value)) },
            mapped = preview(mapped), sent = preview(sent),
        )
        reads = 0; changes = 0; sends = 0; windowStartMs = nowMs
        return state
    }
}

/** Actual protocol channel IDs, regardless of optional names. */
internal fun actualStreamChannels(channels: JSONArray): Set<Int> {
    val result = LinkedHashSet<Int>()
    for (i in 0 until channels.length()) {
        val raw = channels.optJSONObject(i)?.opt("channel_id") as? Number ?: error("invalid Hue channel")
        val n = raw.toInt()
        require(raw.toDouble() == n.toDouble() && n in 0..255 && result.add(n)) { "invalid Hue channel" }
    }
    require(result.isNotEmpty()) { "no Hue channels" }
    return result
}

/** Only opt out of streaming when an unambiguous gradient light ownership is proven.
 * Missing metadata or ambiguous display names leave the affected channels in the stream.
 */
internal fun preciseRestChannels(
    channels: JSONArray, names: Map<Int, String>, candidates: Map<String, String>,
    lights: JSONArray, services: JSONArray,
): Map<String, Set<Int>> {
    fun owners(resources: JSONArray): Map<String, String>? {
        val result = HashMap<String, String>()
        for (i in 0 until resources.length()) {
            val obj = resources.optJSONObject(i) ?: return null
            val id = obj.optString("id")
            val owner = obj.optJSONObject("owner")?.optString("rid").orEmpty()
            if (id.isBlank() || owner.isBlank() || result.put(id, owner) != null) return null
        }
        return result
    }
    val lightOwners = owners(lights) ?: return emptyMap()
    val serviceOwners = owners(services) ?: return emptyMap()
    // Require complete member ownership to prove that no hidden grouped or unnamed
    // channel belongs to the candidate light. This only gates optional REST mode.
    val memberServices = HashMap<Int, List<String>>()
    for (i in 0 until channels.length()) {
        val ch = channels.optJSONObject(i) ?: return emptyMap()
        val id = ch.optInt("channel_id", -1)
        val members = ch.optJSONArray("members") ?: return emptyMap()
        if (members.length() == 0) return emptyMap()
        val list = ArrayList<String>()
        for (m in 0 until members.length()) {
            val service = members.optJSONObject(m)?.optJSONObject("service") ?: return emptyMap()
            val rid = service.optString("rid")
            if (service.optString("rtype") != "entertainment" || rid !in serviceOwners) return emptyMap()
            list.add(rid)
        }
        if (memberServices.put(id, list) != null) return emptyMap()
    }
    val out = HashMap<String, Set<Int>>()
    for ((name, lightId) in candidates) {
        val owner = lightOwners[lightId] ?: continue
        val resource = (0 until lights.length()).mapNotNull { lights.optJSONObject(it) }
            .singleOrNull { it.optString("id") == lightId } ?: continue
        if ((resource.optJSONObject("gradient")?.optInt("points_capable", 0) ?: 0) < 5) continue
        if (lightOwners.values.count { it == owner } != 1) continue
        val ids = memberServices.filterValues { list -> list.any { serviceOwners[it] == owner } }.keys
        if (ids.size < 2) continue
        if (ids.any { memberServices[it]?.size != 1 }) continue
        if (ids.map { memberServices[it]!!.single() }.distinct().size != 1) continue
        if (names.filterValues { it == name }.keys != ids) continue
        out[name] = ids
    }
    return out
}

/** A black RGB sample is not an Ambilight on/off signal. */
// Retain the proven upstream compatibility path when TV state cannot be
// determined. Nonblack *processed* signal is evidence; measured pixels may
// remain nonblack when Ambilight is explicitly off and cannot be used here.
internal fun canStartAmbilight(enabled: Boolean?, processedSignal: Boolean = false) =
    enabled == true || (enabled == null && processedSignal)
internal fun canContinueAmbilight(enabled: Boolean?) = enabled != false


/** REST cache advances only on a successful, validated bridge reply. */
enum class GradientResult { SENT, SKIPPED, FAILED }
internal class GradientPayloadCache {
    private var last: String? = null
    fun attempt(payload: String, send: () -> Boolean): GradientResult {
        if (last == payload) return GradientResult.SKIPPED
        if (!runCatching(send).getOrDefault(false)) {
            // A timeout may have been applied by the bridge even without an ACK.
            // Invalidate the previous cache so the next desired state is retried.
            last = null
            return GradientResult.FAILED
        }
        last = payload
        return GradientResult.SENT
    }
}
