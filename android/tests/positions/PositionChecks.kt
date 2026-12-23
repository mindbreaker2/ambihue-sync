package io.github.doc_clemens.ambihue

import android.content.MemoryContext
import org.json.JSONArray
import org.json.JSONObject

private var tests = 0
private fun checkCase(condition: Boolean, label: String) {
    check(condition) { label }; tests++; println("PASS $label")
}
private fun channel(id: Int, rid: String?, x: Double, z: Double, index: Int = 0): JSONObject {
    val member = if (rid == null) JSONArray() else JSONArray().put(
        JSONObject().put("service", JSONObject().put("rid", rid).put("rtype", "entertainment")).put("index", index))
    return JSONObject().put("channel_id", id).put("position", JSONObject().put("x", x).put("z", z)).put("members", member)
}
private fun override(id: Int, binding: String, x: Double, z: Double): JSONObject =
    JSONObject().put(id.toString(), JSONObject().put("binding", binding).put("x", x).put("z", z))
fun main() {
    val channels = JSONArray().put(channel(1, "lamp-one", 0.0, -1.0))
    val names = mapOf(1 to "Regular")
    val local = override(1, "lamp-one:0", 0.0, 1.0)
    val natural = PositionOverrides.describe(channels, names, emptySet(), JSONObject()).single()
    checkCase(natural.editable && !natural.overridden && natural.z == -1.0, "Hue position remains default")
    val top = PositionOverrides.describe(channels, names, emptySet(), local).single()
    checkCase(top.overridden && top.hueZ == -1.0 && top.z == 1.0, "local top override")
    checkCase(!PositionOverrides.describe(JSONArray().put(channel(1,"different",-1.0,0.0)), names, emptySet(), local).single().overridden, "stale channel membership cannot move another lamp")
    checkCase(!PositionOverrides.describe(channels, names, emptySet(), override(1,"lamp-one:0",2.0,0.0)).single().overridden, "out-of-range stored override ignored")
    checkCase(!PositionOverrides.validCoordinate(Double.NaN) && !PositionOverrides.validCoordinate(Double.POSITIVE_INFINITY) && !PositionOverrides.validCoordinate(1.01), "invalid numbers refused")
    checkCase(!PositionOverrides.describe(channels,names,emptySet(),local,false).single().editable, "unknown metadata blocks override")
    checkCase(!PositionOverrides.describe(channels,names,setOf("Regular"),local).single().editable, "protected gradient/strip untouched")
    checkCase(!PositionOverrides.describe(JSONArray().put(channel(1,null,0.0,0.0)),names,emptySet(),local).single().editable, "unresolved channel excluded")
    val mult = JSONArray().put(channel(1,"lamp-one",-1.0,-1.0)).put(channel(2,"lamp-one",1.0,-1.0,1))
    val multiNames = mapOf(1 to "Gradient",2 to "Gradient")
    checkCase(PositionOverrides.describe(mult,multiNames,emptySet(),local).all { !it.editable && !it.overridden }, "multi-channel service excluded")
    val grouped = channel(2,"lamp-one",1.0,0.0,1)
    grouped.getJSONArray("members").put(channel(3,"other-lamp",0.0,0.0).getJSONArray("members").getJSONObject(0))
    val mixed=JSONArray().put(channel(1,"lamp-one",0.0,-1.0)).put(grouped)
    checkCase(!PositionOverrides.describe(mixed,mapOf(1 to "Regular",2 to "Group"),emptySet(),local).first().editable, "service also present in multi-member channel excluded")
    val dupNames = JSONArray().put(channel(1,"lamp-one",-1.0,0.0)).put(channel(2,"lamp-two",1.0,0.0))
    checkCase(PositionOverrides.describe(dupNames,mapOf(1 to "Same",2 to "Same"),emptySet(),local).all { !it.editable }, "ambiguous duplicate names excluded")
    val topo=JSONObject().put("left",1).put("right",1).put("top",1).put("bottom",1)
    val colors=mapOf(("left" to 0) to floatArrayOf(0f,0f,0f), ("right" to 0) to floatArrayOf(0f,0f,0f),
        ("top" to 0) to floatArrayOf(1f,0f,0f), ("bottom" to 0) to floatArrayOf(0f,0f,1f))
    val defaultMapped=Mapper(topo,channels,names,JSONObject(),120).map(colors).getValue(1)
    val mapped=Mapper(topo,channels,names,JSONObject(),120,overrides=local).map(colors).getValue(1)
    checkCase(defaultMapped[2]>.9f && mapped[0]>.9f && defaultMapped[0]<.1f && mapped[2]<.1f, "actual mapper follows per-lamp position, not screen average")
    val gradient1=Mapper(topo,mult,multiNames,JSONObject(),120).map(colors)
    val gradient2=Mapper(topo,mult,multiNames,JSONObject(),120,overrides=local).map(colors)
    checkCase(gradient1.entries.all { (id,c) -> c.contentEquals(gradient2.getValue(id)) }, "gradient mapping unchanged by invalid override")
    val partialTopo=JSONObject().put("left",2).put("right",2).put("top",4)
    val partial=mapOf(("left" to 0) to floatArrayOf(0f,0f,1f), ("right" to 0) to floatArrayOf(0f,0f,1f),
       ("top" to 1) to floatArrayOf(1f,0f,0f), ("top" to 2) to floatArrayOf(1f,0f,0f))
    checkCase(Mapper(partialTopo,channels,names,JSONObject(),120).map(partial).getValue(1).all { it.isFinite() }, "partial Ambilight frame missing top corners is safe")
    val ctx=MemoryContext();val prefs=Prefs(ctx);prefs.areaId="area-one"
    val area=Hue.Area("area-one","Area",channels);val hue=Hue(names)
    PositionOverrides.save(hue,area,prefs,1,0.0,1.0)
    checkCase(PositionOverrides.list(hue,area,Prefs(ctx)).single().overridden, "override persists across Prefs instances")
    prefs.areaId="area-two"
    checkCase(prefs.positionOverrides("area-two").length()==0, "other area isolated")
    checkCase(runCatching { PositionOverrides.save(hue,area,prefs,1,0.0,0.0) }.isFailure, "stale area mutation rejected")
    prefs.areaId="area-one";PositionOverrides.reset(area,prefs,1)
    checkCase(!PositionOverrides.list(hue,area,prefs).single().overridden, "reset restores Hue default")
    val gradientHue=Hue(names,mapOf("Regular" to "gradient-rid"))
    checkCase(runCatching { PositionOverrides.save(gradientHue,area,prefs,1,0.0,0.0) }.isFailure, "gradient write rejected")
    for (failure in listOf("http","rest_error","errors_absent","missing")) {
        checkCase(runCatching { PositionOverrides.list(Hue(names,failure=failure),area,prefs) }.isFailure, "strict metadata rejects $failure")
    }
    prefs.mode="always";prefs.mode="off"
    checkCase(Prefs(ctx).mode=="off" && Prefs(ctx).lastActiveMode=="always", "last active mode retained")
    checkCase(prefs.sofaType=="straight", "room default for existing installs")
    val beforePositions=prefs.positionOverrides("area-one").toString()
    val beforeRoomMapping=Mapper(topo,channels,names,JSONObject(),120,overrides=prefs.positionOverrides("area-one")).map(colors)
    for (sofa in listOf("left-l","right-l","straight")) {
        prefs.sofaType=sofa
        checkCase(Prefs(ctx).sofaType==sofa, "sofa $sofa persists across Prefs instances")
        checkCase(prefs.positionOverrides("area-one").toString()==beforePositions, "sofa $sofa does not modify lamp coordinates")
        val afterRoomMapping=Mapper(topo,channels,names,JSONObject(),120,overrides=prefs.positionOverrides("area-one")).map(colors)
        checkCase(beforeRoomMapping.entries.all { (id,c) -> c.contentEquals(afterRoomMapping.getValue(id)) }, "sofa $sofa does not affect colour mapping")
    }
    checkCase(runCatching { prefs.sofaType="invalid" }.isFailure && prefs.sofaType=="straight", "invalid sofa rejected without mutation")
    ctx.getSharedPreferences("ambihue",0).edit().putString(Prefs.SOFA_PREF_KEY,"invalid-value").apply()
    checkCase(Prefs(ctx).sofaType=="straight", "corrupt preference safely falls back")
    println("$tests tests PASS")
}
