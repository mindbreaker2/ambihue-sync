package io.github.doc_clemens.ambihue

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

data class LampCalibration(val intensity: Float = 1f, val reactivity: Float = 1f) {
    init { require(intensity.isFinite() && intensity in 0f..1f && reactivity.isFinite() && reactivity in 0.5f..2f) { "invalid calibration" } }
    companion object {
        fun parse(i: Number, r: Number): LampCalibration {
            require(i.toDouble() in 0.0..1.0 && r.toDouble() in 0.5..2.0) { "invalid calibration" }
            return LampCalibration(i.toFloat(),r.toFloat())
        }
    }
}
typealias Zone = Pair<String, Int>

/**
 * Local position overrides for ordinary entertainment channels only.
 * A stored channel ID must still refer to the same single Hue member/index.
 */
object PositionOverrides {
    data class Row(
        val channelId: Int, val name: String, val hueX: Double, val hueZ: Double,
        val x: Double, val z: Double, val overridden: Boolean, val editable: Boolean,
        val reason: String?, val binding: String?,
        val calibration: LampCalibration = LampCalibration(), val calibrationOverridden: Boolean = false,
    ) {
        val bindingTag: String? get() = binding?.let { java.security.MessageDigest.getInstance("SHA-256")
            .digest(it.toByteArray(Charsets.UTF_8)).joinToString("") { b -> "%02x".format(b.toInt() and 0xff) } }
        fun toJson(): JSONObject = JSONObject()
            .put("channelId", channelId).put("name", name)
            .put("hueX", hueX).put("hueZ", hueZ).put("x", x).put("z", z)
            .put("overridden", overridden).put("editable", editable)
            .put("bindingTag",bindingTag ?: JSONObject.NULL).put("reason", reason ?: JSONObject.NULL).put("intensity",calibration.intensity.toDouble())
            .put("reactivity",calibration.reactivity.toDouble()).put("calibrationOverridden",calibrationOverridden)
    }

    fun validCoordinate(v: Double) = v.isFinite() && v in -1.0..1.0
    fun validBinding(v: String) = v.matches(Regex("[A-Za-z0-9-]{1,128}:[0-9]{1,3}"))

    private fun serviceId(member: JSONObject): String? {
        val service = member.optJSONObject("service") ?: return null
        if (service.optString("rtype") != "entertainment") return null
        val rid = service.optString("rid")
        return rid.takeIf { it.matches(Regex("[A-Za-z0-9-]{1,128}")) }
    }

    private fun memberService(ch: JSONObject): String? {
        val members = ch.optJSONArray("members") ?: return null
        if (members.length() != 1) return null
        return serviceId(members.optJSONObject(0) ?: return null)
    }

    private fun allServices(ch: JSONObject): List<String> {
        val members = ch.optJSONArray("members") ?: return emptyList()
        return (0 until members.length()).mapNotNull { i -> members.optJSONObject(i)?.let(::serviceId) }
    }

    private fun binding(ch: JSONObject): String? {
        val rid = memberService(ch) ?: return null
        val index = ch.getJSONArray("members").getJSONObject(0).opt("index")
        if (index !is Number || index.toDouble() != index.toInt().toDouble() || index.toInt() !in 0..999) return null
        return "$rid:${index.toInt()}"
    }

    fun describe(
        channels: JSONArray, names: Map<Int, String>, protectedNames: Set<String>,
        overrides: JSONObject, metadataKnown: Boolean = true, calibrations: JSONObject = JSONObject(),
    ): List<Row> {
        val all = (0 until channels.length()).mapNotNull { channels.optJSONObject(it) }
        val services = all.flatMap(::allServices).groupingBy { it }.eachCount()
        val nameCounts = names.values.groupingBy { it }.eachCount()
        val channelIds = all.mapNotNull { it.opt("channel_id") as? Number }.map { it.toInt() }.groupingBy { it }.eachCount()
        return all.mapNotNull { ch ->
            val rawId = ch.opt("channel_id") as? Number ?: return@mapNotNull null
            val id = rawId.toInt()
            if (rawId.toDouble() != id.toDouble() || id !in 0..255 || channelIds[id] != 1) return@mapNotNull null
            val pos = ch.optJSONObject("position") ?: return@mapNotNull null
            val hx = (pos.opt("x") as? Number)?.toDouble() ?: return@mapNotNull null
            val hz = (pos.opt("z") as? Number)?.toDouble() ?: return@mapNotNull null
            if (!hx.isFinite() || !hz.isFinite()) return@mapNotNull null
            val member = memberService(ch)
            val bind = binding(ch)
            val name = names[id]
            val reason = when {
                !metadataKnown -> "metadata_unknown"
                name.isNullOrBlank() || member == null || bind == null -> "channel_unresolved"
                services[member] != 1 || nameCounts[name] != 1 || name in protectedNames -> "gradient_or_multichannel"
                else -> null
            }
            val saved = overrides.optJSONObject(id.toString())
            val sx = (saved?.opt("x") as? Number)?.toDouble()
            val sz = (saved?.opt("z") as? Number)?.toDouble()
            val applied = reason == null && saved?.optString("binding") == bind &&
                sx != null && sz != null && validCoordinate(sx) && validCoordinate(sz)
            val c = calibrations.optJSONObject(id.toString())
            val calibration = if(reason == null && c != null && c.optString("binding") == bind) runCatching {
                LampCalibration.parse(c.opt("intensity") as Number,c.opt("reactivity") as Number)
            }.getOrNull() else null
            Row(id, name ?: "Canal $id", hx, hz, if (applied) sx!! else hx, if (applied) sz!! else hz,
                applied, reason == null, reason, bind, calibration ?: LampCalibration(), calibration != null)
        }.sortedBy { it.channelId }
    }

    data class Metadata(val names: Map<Int, String>, val protectedNames: Set<String>)

    /** Strict CLIP v2 read; unlike the legacy streaming fallback, an unavailable
     * resource must never masquerade as an empty resource in the editor. */
    private fun strictResources(hue: Hue, resource: String): List<JSONObject> {
        require(resource in setOf("entertainment", "device", "light"))
        val response = hue.req("GET", "/clip/v2/resource/$resource")
        require(response.code in 200..299) { "position metadata unavailable" }
        val obj = JSONObject(response.body)
        val errors = obj.optJSONArray("errors")
        require(errors != null && errors.length() == 0) { "position metadata unavailable" }
        val data = obj.optJSONArray("data") ?: throw IllegalStateException("position metadata unavailable")
        return (0 until data.length()).map { data.getJSONObject(it) }
    }

    fun metadata(hue: Hue, area: Hue.Area): Metadata {
        fun byId(rows: List<JSONObject>): Map<String, JSONObject> {
            val result = rows.associateBy { it.getString("id") }
            require(result.size == rows.size && result.keys.none { it.isBlank() }) { "position metadata ambiguous" }
            return result
        }
        val services = byId(strictResources(hue, "entertainment"))
        val devices = byId(strictResources(hue, "device"))
        val lights = byId(strictResources(hue, "light")).values
            .groupBy { it.getJSONObject("owner").getString("rid") }
        val names = HashMap<Int, String>()
        val protected = HashSet<String>()
        for (i in 0 until area.channels.length()) {
            val ch = area.channels.getJSONObject(i)
            val id = ch.getInt("channel_id")
            val members = ch.getJSONArray("members")
            require(members.length() > 0) { "position metadata incomplete" }
            for (j in 0 until members.length()) {
                val rid = serviceId(members.getJSONObject(j))
                    ?: throw IllegalStateException("position metadata incomplete")
                val owner = services[rid]?.getJSONObject("owner")?.getString("rid")
                    ?: throw IllegalStateException("position metadata incomplete")
                val name = devices[owner]?.getJSONObject("metadata")?.getString("name")
                    ?: throw IllegalStateException("position metadata incomplete")
                val ownerLights = lights[owner] ?: throw IllegalStateException("position metadata incomplete")
                require(name.isNotBlank() && ownerLights.isNotEmpty()) { "position metadata incomplete" }
                if (j == 0) {
                    require(names.put(id, name) == null) { "position metadata ambiguous" }
                }
                // Any gradient metadata, multiple light resources, or grouped members
                // preserve the upstream geometry instead of guessing an association.
                if (members.length() > 1 || ownerLights.size != 1 ||
                    ownerLights.any { it.has("gradient") && !it.isNull("gradient") }) protected.add(name)
            }
        }
        return Metadata(names, protected)
    }

    fun list(hue: Hue, area: Hue.Area, prefs: Prefs): List<Row> {
        val metadata = metadata(hue, area)
        val protected = metadata.protectedNames + prefs.lights.keys().asSequence().toSet()
        return describe(area.channels, metadata.names, protected, prefs.positionOverrides(area.id), calibrations=prefs.lampCalibrations(area.id))
    }

    fun save(hue: Hue, area: Hue.Area, prefs: Prefs, channelId: Int, x: Double, z: Double, bindingTag: String? = null) {
        require(validCoordinate(x) && validCoordinate(z)) { "position must be in [-1,1]" }
        require(area.id == prefs.areaId) { "area changed" }
        val row = list(hue, area, prefs).singleOrNull { it.channelId == channelId }
            ?: throw IllegalArgumentException("channel not found")
        require(row.editable && row.binding != null && (bindingTag==null || row.bindingTag==bindingTag)) { "channel changed or not editable" }
        prefs.savePositionOverride(area.id, channelId, row.binding, x, z)
    }

    fun saveCalibration(hue: Hue, area: Hue.Area, prefs: Prefs, channelId: Int, calibration: LampCalibration, bindingTag: String? = null) {
        require(area.id == prefs.areaId) { "area changed" }
        val row=list(hue,area,prefs).singleOrNull { it.channelId==channelId } ?: throw IllegalArgumentException("channel not found")
        require(row.editable && row.binding != null && (bindingTag==null || row.bindingTag==bindingTag)) { "channel changed or not editable" }
        prefs.saveLampCalibration(area.id,channelId,row.binding,calibration)
    }
    fun requireBinding(hue: Hue, area: Hue.Area, prefs: Prefs, channelId: Int, tag: String) {
        require(list(hue,area,prefs).any { it.channelId==channelId && it.editable && it.bindingTag==tag }) { "channel changed or not editable" }
    }
    fun resetCalibration(area: Hue.Area, prefs: Prefs, channelId: Int) {
        require(area.id == prefs.areaId && (0 until area.channels.length()).any {
            area.channels.optJSONObject(it)?.optInt("channel_id",-1)==channelId
        }) { "channel not found" }
        prefs.resetLampCalibration(area.id,channelId)
    }
    fun reset(area: Hue.Area, prefs: Prefs, channelId: Int) {
        require(area.id == prefs.areaId && (0 until area.channels.length()).any {
            area.channels.optJSONObject(it)?.optInt("channel_id", -1) == channelId
        }) { "channel not found" }
        prefs.resetPositionOverride(area.id, channelId)
    }
}

/**
 * Maps Ambilight zones (screen edges) onto Hue entertainment channels.
 * Screen space: u = -1 left .. 1 right, v = -1 bottom .. 1 top.
 * Hue channel positions: x = left/right, y = depth (ignored), z = height.
 */
class Mapper(
    topology: JSONObject,
    channels: JSONArray,
    names: Map<Int, String>,
    lights: JSONObject,
    tvWidthCm: Int,
    private val spread: Float = 0.3f,
    overrides: JSONObject = JSONObject(),
    protectedNames: Set<String> = emptySet(),
    positionMetadataKnown: Boolean = true,
    calibrations: JSONObject = JSONObject(),
) {
    val calibrations: Map<Int,LampCalibration>
    private val zones = HashMap<Zone, FloatArray>()
    private val mapping = HashMap<Int, List<Pair<Float, Zone>>>()
    private val tops = ArrayList<Pair<Float, Zone>>()
    private val hasBottom: Boolean

    init {
        val nl = topology.optInt("left"); val nt = topology.optInt("top")
        val nr = topology.optInt("right"); val nb = topology.optInt("bottom")
        for (i in 0 until nl) zones["left" to i] = floatArrayOf(-1f, -1f + (2 * i + 1f) / nl)
        for (i in 0 until nt) zones["top" to i] = floatArrayOf(-1f + (2 * i + 1f) / nt, 1f)
        for (i in 0 until nr) zones["right" to i] = floatArrayOf(1f, -1f + (2 * i + 1f) / nr)
        for (i in 0 until nb) zones["bottom" to i] = floatArrayOf(1f - (2 * i + 1f) / nb, -1f)
        hasBottom = nb > 0
        if (!hasBottom) for (i in 0 until 15) zones["vbottom" to i] = floatArrayOf(-1f + (2 * i + 1f) / 15, -1f)
        for ((k, p) in zones) if (k.first == "top") tops.add(p[0] to k)
        tops.sortBy { it.first }

        // sample points per channel: (u, v, gain)
        val samples = HashMap<Int, List<FloatArray>>()
        val byLight = HashMap<String, MutableList<Int>>()
        val pos = HashMap<Int, FloatArray>()
        val rows = PositionOverrides.describe(
            channels, names, protectedNames + lights.keys().asSequence().toSet(), overrides, positionMetadataKnown, calibrations,
        )
        this.calibrations = rows.filter { it.calibrationOverridden }.associate { it.channelId to it.calibration }
        val overridden = rows.filter { it.overridden }.associateBy { it.channelId }
        for (i in 0 until channels.length()) {
            val ch = channels.getJSONObject(i)
            val id = ch.getInt("channel_id")
            val p = ch.getJSONObject("position")
            pos[id] = floatArrayOf(p.getDouble("x").toFloat(), p.getDouble("z").toFloat())
            val local = overridden[id]
            samples[id] = listOf(floatArrayOf(local?.x?.toFloat() ?: pos[id]!![0], local?.z?.toFloat() ?: pos[id]!![1], 1f))
            names[id]?.let { byLight.getOrPut(it) { mutableListOf() }.add(id) }
        }
        // strips wider than the TV: spread the channels over the physical strip, picture on the TV-wide middle
        for (name in lights.keys()) {
            val o = lights.optJSONObject(name) ?: continue
            val ids = byLight[name]?.sortedBy { pos[it]!![0] }?.let { if (o.optBoolean("reverse")) it.reversed() else it } ?: continue
            val (uL, uR) = stripExtent(o, tvWidthCm) ?: continue
            val fade = o.optBoolean("fade", true)
            val v = o.optDouble("v", -1.15).toFloat()
            val n = ids.size
            ids.forEachIndexed { idx, id ->
                val a0 = uL + (uR - uL) * idx / n
                val a1 = uL + (uR - uL) * (idx + 1) / n
                samples[id] = (0 until 7).map { j ->
                    val u = a0 + (a1 - a0) * (j + 0.5f) / 7
                    floatArrayOf(u.coerceIn(-1f, 1f), v, fadeAt(u, uL, uR, fade))
                }
            }
        }
        for ((id, ss) in samples) {
            val acc = HashMap<Zone, Float>()
            for (s in ss) {
                val w = zones.map { (k, z) ->
                    val d2 = (s[0] - z[0]).pow(2) + (s[1] - z[1]).pow(2)
                    k to exp(-d2 / (2 * spread * spread))
                }
                val sum = w.sumOf { it.second.toDouble() }.toFloat().takeIf { it > 0 } ?: 1f
                for ((k, x) in w) acc[k] = (acc[k] ?: 0f) + s[2] * x / sum / ss.size
            }
            // Preserve the original intended total gain (including strip fade),
            // not unit gain indiscriminately. If all small positive weights
            // were pruned, retain the original distribution.
            val total=acc.values.sum()
            val retained=acc.filter { it.value > 0.01f }.ifEmpty { acc }
            val kept=retained.values.sum()
            mapping[id] = retained.map { (k,w) -> (if(kept>0f) w*total/kept else 0f) to k }
        }
    }

    val channelIds: Set<Int> get() = mapping.keys

    companion object {
        /**
         * Physical extent of a light strip in screen units (TV picture = -1..1), from the light's settings:
         * leftCm/rightCm = distance from the TV centre to the strip's left/right end (asymmetric strips),
         * or lengthCm for a strip centred under the TV. null = no strip geometry set.
         */
        fun stripExtent(o: JSONObject, tvWidthCm: Int): Pair<Float, Float>? {
            val half = tvWidthCm / 2f
            if (o.has("leftCm") && o.has("rightCm"))
                return -o.getDouble("leftCm").toFloat() / half to o.getDouble("rightCm").toFloat() / half
            val len = o.optDouble("lengthCm", 0.0).toFloat()
            if (len <= 0) return null
            if (len <= tvWidthCm) return -1f to 1f   // not wider than the TV: spread over the whole picture
            return -len / 2 / half to len / 2 / half
        }

        /** Strip parts beyond the picture carry the edge colour and fade out towards the strip's end. */
        fun fadeAt(u: Float, uL: Float, uR: Float, fade: Boolean): Float {
            if (!fade) return 1f
            if (u < -1 && uL < -1) return max(0f, 1 - (-1 - u) / (-1 - uL))
            if (u > 1 && uR > 1) return max(0f, 1 - (u - 1) / (uR - 1))
            return 1f
        }
    }

    private fun topAt(cols: Map<Zone, FloatArray>, u: Float): FloatArray? {
        if (tops.isEmpty()) return null
        if (u <= tops.first().first) return cols[tops.first().second]
        for (i in 0 until tops.size - 1) {
            val (u0, k0) = tops[i]; val (u1, k1) = tops[i + 1]
            if (u <= u1) {
                val c0 = cols[k0] ?: return null; val c1 = cols[k1] ?: return null
                val t = (u - u0) / (u1 - u0)
                return FloatArray(3) { c0[it] * (1 - t) + c1[it] * t }
            }
        }
        return cols[tops.last().second]
    }

    /**
     * No bottom LEDs: estimate the bottom edge from all zones – each top-edge column corrected by the
     * top-to-bottom change seen at the sides (lowest side zones weighted with the next one up a little).
     */
    private fun withVirtualBottom(cols: Map<Zone, FloatArray>): Map<Zone, FloatArray> {
        if (hasBottom) return cols
        fun low(side: String): FloatArray? {
            val c0 = cols[side to 0] ?: return null
            val c1 = cols[side to 1] ?: return c0
            return FloatArray(3) { c0[it] * 0.8f + c1[it] * 0.2f }
        }
        val l = low("left") ?: return cols
        val r = low("right") ?: return cols
        val out = HashMap(cols)
        for ((k, z) in zones) {
            if (k.first != "vbottom") continue
            val u = z[0]; val t = (u + 1) / 2
            val side = FloatArray(3) { l[it] * (1 - t) + r[it] * t }
            val top = topAt(cols, u)
            out[k] = if (top == null) side else {
                // Coons patch: the top-edge column above, shifted by how the colour changes from top to bottom
                // at the two sides (lowest side zones vs. top corners), blended linearly across the picture.
                // Every column keeps its own colour, the corners match the lowest side LEDs.
                val tl = cols[tops.first().second]; val tr = cols[tops.last().second]
                if (tl == null || tr == null) side else
                    FloatArray(3) { (top[it] + (l[it] - tl[it]) * (1 - t) + (r[it] - tr[it]) * t).coerceIn(0f, 1f) }
            }
        }
        return out
    }

    fun map(cols: Map<Zone, FloatArray>): Map<Int, FloatArray> {
        val full = withVirtualBottom(cols)
        return mapping.mapValues { (_, ws) ->
            val c = FloatArray(3)
            for ((w, k) in ws) full[k]?.let { z -> for (i in 0..2) c[i] += w * z[i] }
            c
        }
    }
}

/** Exponential smoothing with faster reaction on scene cuts, plus colour tuning. */
class Smoother {
    private val state = HashMap<Int, FloatArray>()
    private var last = System.nanoTime()

    fun step(target: Map<Int, FloatArray>, tauMs: Int, brightness: Float, saturation: Float, sceneCut: Float = 0.35f, calibrations: Map<Int,LampCalibration> = emptyMap()): Map<Int, FloatArray> {
        val now = System.nanoTime()
        val dt = (now - last) / 1e9f
        last = now
        val out = HashMap<Int, FloatArray>()
        for ((id, t) in target) {
            val p = state[id] ?: t.copyOf()
            val jump = (0..2).maxOf { abs(t[it] - p[it]) }
            val calibration = calibrations[id] ?: LampCalibration()
            val tau = (if (jump > sceneCut) tauMs / 4f else tauMs.toFloat()) / (1000f * calibration.reactivity)
            val k = if (tau > 0) 1 - exp(-dt / tau) else 1f
            val n = FloatArray(3) { p[it] + (t[it] - p[it]) * k }
            state[id] = n
            var (r, g, b) = Triple(n[0], n[1], n[2])
            if (saturation != 1f) {
                val y = 0.2126f * r + 0.7152f * g + 0.0722f * b
                r = y + (r - y) * saturation; g = y + (g - y) * saturation; b = y + (b - y) * saturation
            }
            out[id] = floatArrayOf((r * brightness * calibration.intensity).coerceIn(0f, 1f), (g * brightness * calibration.intensity).coerceIn(0f, 1f), (b * brightness * calibration.intensity).coerceIn(0f, 1f))
        }
        return out
    }

    fun reset() = state.clear()
}
