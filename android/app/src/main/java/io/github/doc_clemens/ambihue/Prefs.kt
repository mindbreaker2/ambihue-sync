package io.github.doc_clemens.ambihue

import android.content.Context
import org.json.JSONObject

enum class FrameSource { AUTO, PROCESSED, MEASURED;
    val wire get() = name.lowercase()
    companion object { fun parse(s: String) = values().singleOrNull { it.wire == s } ?: throw IllegalArgumentException("invalid source") }
}
enum class ProfileId { FILM, GAME;
    val wire get() = name.lowercase()
    companion object { fun parse(s: String) = values().singleOrNull { it.wire == s } ?: throw IllegalArgumentException("invalid profile") }
}
data class SyncProfile(val id: ProfileId, val brightness: Float, val saturation: Float, val smoothingMs: Int, val source: FrameSource) {
    init { require(brightness.isFinite() && brightness in 0.05f..1f && saturation.isFinite() && saturation in 0f..2f && smoothingMs in 0..3000) { "invalid profile settings" } }
    fun toJson() = JSONObject().put("brightness",brightness.toDouble()).put("saturation",saturation.toDouble()).put("smoothingMs",smoothingMs).put("source",source.wire)
    companion object {
        fun parse(id: ProfileId, j: JSONObject): SyncProfile {
            require(j.keys().asSequence().toSet() == setOf("brightness","saturation","smoothingMs","source")) { "invalid profile settings" }
            val b = j.opt("brightness") as? Number ?: throw IllegalArgumentException("invalid brightness")
            val s = j.opt("saturation") as? Number ?: throw IllegalArgumentException("invalid saturation")
            val t = j.opt("smoothingMs") as? Number ?: throw IllegalArgumentException("invalid smoothing")
            require(b.toDouble() in 0.05..1.0 && s.toDouble() in 0.0..2.0 && t.toDouble() == t.toInt().toDouble() && t.toInt() in 0..3000) { "invalid profile settings" }
            return SyncProfile(id,b.toFloat(),s.toFloat(),t.toInt(), FrameSource.parse(j.opt("source") as? String ?: throw IllegalArgumentException("invalid source")))
        }
    }
}
data class ProfileSet(val active: ProfileId, val film: SyncProfile, val game: SyncProfile) {
    init { require(film.id == ProfileId.FILM && game.id == ProfileId.GAME) }
    val current get() = if (active == ProfileId.FILM) film else game
    fun toJson() = JSONObject().put("version",1).put("active",active.wire).put("profiles",JSONObject().put("film",film.toJson()).put("game",game.toJson()))
    companion object {
        fun parse(j: JSONObject): ProfileSet {
            require(j.opt("version") == 1) { "unknown profile version" }
            val profiles = j.getJSONObject("profiles")
            return ProfileSet(ProfileId.parse(j.getString("active")),SyncProfile.parse(ProfileId.FILM,profiles.getJSONObject("film")),SyncProfile.parse(ProfileId.GAME,profiles.getJSONObject("game")))
        }
    }
}

/** All settings live in one SharedPreferences file. */
class Prefs(ctx: Context) {
    private val p = ctx.getSharedPreferences("ambihue", Context.MODE_PRIVATE)

    var tvHost: String get() = p.getString("tv_host", "127.0.0.1")!!; set(v) = p.edit().putString("tv_host", v).apply()
    var tvUser: String? get() = p.getString("tv_user", null); set(v) = p.edit().putString("tv_user", v).apply()
    var tvPass: String? get() = p.getString("tv_pass", null); set(v) = p.edit().putString("tv_pass", v).apply()

    var bridgeIp: String? get() = p.getString("bridge_ip", null); set(v) = p.edit().putString("bridge_ip", v).apply()
    var appKey: String? get() = p.getString("app_key", null); set(v) = p.edit().putString("app_key", v).apply()
    var clientKey: String? get() = p.getString("client_key", null); set(v) = p.edit().putString("client_key", v).apply()
    var areaId: String? get() = p.getString("area_id", null); set(v) = p.edit().putString("area_id", v).apply()
    var areaName: String? get() = p.getString("area_name", null); set(v) = p.edit().putString("area_name", v).apply()

    /** "ambilight" = sync while the TV's Ambilight is on, "always", "off" */
    var mode: String
        get() = p.getString("mode", "ambilight")!!
        set(v) {
            if (v !in setOf("ambilight", "always", "off")) return
            val e = p.edit().putString("mode", v)
            if (v != "off") e.putString("last_active_mode", v)
            e.apply()
        }
    val lastActiveMode: String
        get() = p.getString("last_active_mode", mode.takeIf { it == "ambilight" || it == "always" } ?: "ambilight")
            ?.takeIf { it == "ambilight" || it == "always" } ?: "ambilight"
    var smoothingMs: Int get() = syncProfile().smoothingMs; set(v) { patchActiveProfile(smoothingMs=v) }
    var brightness: Float get() = syncProfile().brightness; set(v) { patchActiveProfile(brightness=v) }
    /** Gradient light strips: "fast" (3 segments, entertainment stream) or "precise" (5 colour points, slower). */
    var stripMode: String get() = p.getString("strip_mode", "fast")!!; set(v) = p.edit().putString("strip_mode", v).apply()
    var saturation: Float get() = syncProfile().saturation; set(v) { patchActiveProfile(saturation=v) }
    // A single versioned value holds both profiles; concurrent edits to distinct
    // profiles merge under the same lock rather than overwriting either profile.
    private fun legacyProfiles(): ProfileSet {
        val film = SyncProfile(ProfileId.FILM, p.getFloat("brightness",1f).takeIf { it.isFinite() }?.coerceIn(0.05f,1f) ?: 1f,
            p.getFloat("saturation",1f).takeIf { it.isFinite() }?.coerceIn(0f,2f) ?: 1f,
            p.getInt("smoothing_ms",300).coerceIn(0,3000), FrameSource.AUTO)
        return ProfileSet(ProfileId.FILM,film,film.copy(id=ProfileId.GAME,smoothingMs=60))
    }
    private var cachedProfileString: String? = null
    private var cachedProfiles: ProfileSet? = null
    private fun profilesLocked(): ProfileSet {
        val raw = p.getString(PROFILES_PREF_KEY,null)
        if (raw != null && raw == cachedProfileString) cachedProfiles?.let { return it }
        // Do not silently overwrite an unrecognized/corrupt version.
        val result = if (raw == null) legacyProfiles() else ProfileSet.parse(JSONObject(raw))
        if (raw == null) saveProfilesLocked(result) else {
            cachedProfileString = raw; cachedProfiles = result
        }
        return result
    }
    fun profiles(): ProfileSet = synchronized(profileLock) { profilesLocked() }
    fun syncProfile(): SyncProfile = profiles().current
    private fun saveProfilesLocked(v: ProfileSet): ProfileSet {
        val raw = v.toJson().toString()
        p.edit().putString(PROFILES_PREF_KEY,raw).apply()
        cachedProfileString=raw; cachedProfiles=v
        return v
    }
    fun selectProfile(id: ProfileId): ProfileSet = synchronized(profileLock) {
        saveProfilesLocked(profilesLocked().copy(active=id))
    }
    fun updateProfile(profile: SyncProfile): ProfileSet = synchronized(profileLock) {
        val current=profilesLocked()
        saveProfilesLocked(if(profile.id==ProfileId.FILM) current.copy(film=profile) else current.copy(game=profile))
    }
    fun patchActiveProfile(brightness: Float?=null, saturation: Float?=null, smoothingMs: Int?=null): ProfileSet = synchronized(profileLock) {
        val set=profilesLocked(); val old=set.current
        val new=old.copy(brightness=brightness ?: old.brightness,saturation=saturation ?: old.saturation,smoothingMs=smoothingMs ?: old.smoothingMs)
        saveProfilesLocked(if(new.id==ProfileId.FILM) set.copy(film=new) else set.copy(game=new))
    }
    /** Picture width: set by the user, else derived from the TV's model number (e.g. 55" -> 122 cm). 0 resets to automatic. */
    var tvWidthCm: Int
        get() = if (p.contains("tv_width_cm")) p.getInt("tv_width_cm", 122) else TvInfo.diagonalInch?.let { TvInfo.widthCm(it) } ?: 122
        set(v) { if (v <= 0) p.edit().remove("tv_width_cm").apply() else p.edit().putInt("tv_width_cm", v).apply() }
    val tvWidthAuto get() = !p.contains("tv_width_cm") && TvInfo.diagonalInch != null

    /** per light name: {"lengthCm":200,"fade":true} for strips wider than the TV */
    var lights: JSONObject
        get() = runCatching { JSONObject(p.getString("lights", "{}")!!) }.getOrDefault(JSONObject())
        set(v) = p.edit().putString("lights", v.toString()).apply()

    /** Decorative room layout only; never used by the colour mapper. */
    var sofaType: String
        get() = p.getString(SOFA_PREF_KEY, "straight")?.takeIf { it in SOFA_TYPES } ?: "straight"
        set(v) {
            require(v in SOFA_TYPES) { "invalid sofa type" }
            p.edit().putString(SOFA_PREF_KEY, v).apply()
        }

    /** Local positions only. Area/channel IDs plus member binding prevent stale reassignment. */
    fun positionOverrides(areaId: String): JSONObject = synchronized(positionLock) {
        positionStore().optJSONObject(areaId) ?: JSONObject()
    }

    private fun positionStore(): JSONObject =
        runCatching { JSONObject(p.getString("position_overrides", "{}")!!) }.getOrDefault(JSONObject())

    fun savePositionOverride(areaId: String, channelId: Int, binding: String, x: Double, z: Double) = synchronized(positionLock) {
        require(areaId == this.areaId && areaId.matches(Regex("[A-Za-z0-9-]{1,128}"))) { "area changed" }
        require(channelId in 0..255 && PositionOverrides.validBinding(binding) && PositionOverrides.validCoordinate(x) && PositionOverrides.validCoordinate(z)) { "invalid position" }
        val root = positionStore()
        val area = root.optJSONObject(areaId) ?: JSONObject().also {
            require(root.length() < 32) { "too many saved areas" }
            root.put(areaId, it)
        }
        val key = channelId.toString()
        require(area.has(key) || area.length() < 128) { "too many saved channels" }
        area.put(key, JSONObject().put("binding", binding).put("x", x).put("z", z))
        p.edit().putString("position_overrides", root.toString()).apply()
    }

    fun resetPositionOverride(areaId: String, channelId: Int) = synchronized(positionLock) {
        require(areaId == this.areaId && areaId.matches(Regex("[A-Za-z0-9-]{1,128}"))) { "area changed" }
        require(channelId in 0..255) { "invalid channel" }
        val root = positionStore()
        val area = root.optJSONObject(areaId)
        if (area != null) {
            area.remove(channelId.toString())
            if (area.length() == 0) root.remove(areaId)
            p.edit().putString("position_overrides", root.toString()).apply()
        }
    }

    private fun calibrationStore(): JSONObject = runCatching { JSONObject(p.getString(CALIBRATIONS_PREF_KEY,"{}")!!) }.getOrDefault(JSONObject())
    fun lampCalibrations(areaId: String): JSONObject = synchronized(positionLock) {
        calibrationStore().optJSONObject(areaId) ?: JSONObject()
    }
    fun saveLampCalibration(areaId: String, channelId: Int, binding: String, calibration: LampCalibration) = synchronized(positionLock) {
        require(areaId == this.areaId && areaId.matches(Regex("[A-Za-z0-9-]{1,128}"))) { "area changed" }
        require(channelId in 0..255 && PositionOverrides.validBinding(binding)) { "invalid channel" }
        val root = calibrationStore()
        val area = root.optJSONObject(areaId) ?: JSONObject().also {
            require(root.length() < 32) { "too many saved areas" }; root.put(areaId,it)
        }
        val key = channelId.toString()
        require(area.has(key) || area.length() < 128) { "too many saved channels" }
        area.put(key,JSONObject().put("binding",binding).put("intensity",calibration.intensity.toDouble()).put("reactivity",calibration.reactivity.toDouble()))
        p.edit().putString(CALIBRATIONS_PREF_KEY,root.toString()).apply()
    }
    fun resetLampCalibration(areaId: String, channelId: Int) = synchronized(positionLock) {
        require(areaId == this.areaId && areaId.matches(Regex("[A-Za-z0-9-]{1,128}")) && channelId in 0..255) { "area changed or invalid channel" }
        val root=calibrationStore(); val area=root.optJSONObject(areaId)
        if(area != null) {
            area.remove(channelId.toString())
            if(area.length()==0) root.remove(areaId)
            p.edit().putString(CALIBRATIONS_PREF_KEY,root.toString()).apply()
        }
    }
    companion object {
        const val PROFILES_PREF_KEY = "sync_profiles_v1"
        const val CALIBRATIONS_PREF_KEY = "lamp_calibrations_v1"
        private val profileLock = Any()
        const val SOFA_PREF_KEY = "room_sofa_type"
        private val SOFA_TYPES = setOf("straight", "left-l", "right-l")
        private val positionLock = Any()
    }

    /** Secret in the QR code; the phone page needs it for every API call. */
    val webToken: String
        get() = p.getString("web_token", null) ?: java.util.UUID.randomUUID().toString().replace("-", "").take(20)
            .also { p.edit().putString("web_token", it).apply() }

    fun resetPairing() = p.edit().remove("tv_user").remove("tv_pass").remove("bridge_ip").remove("app_key")
        .remove("client_key").remove("area_id").remove("area_name").apply()

    val tvPaired get() = tvUser != null && tvPass != null
    val huePaired get() = bridgeIp != null && appKey != null && clientKey != null
    val ready get() = tvPaired && huePaired && areaId != null

    fun register(l: android.content.SharedPreferences.OnSharedPreferenceChangeListener) = p.registerOnSharedPreferenceChangeListener(l)
    fun unregister(l: android.content.SharedPreferences.OnSharedPreferenceChangeListener) = p.unregisterOnSharedPreferenceChangeListener(l)
}
