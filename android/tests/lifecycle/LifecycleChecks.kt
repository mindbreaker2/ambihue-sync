package io.github.doc_clemens.ambihue

import org.json.JSONObject

fun main() {
    val inactive = Hue.StreamState("inactive", null)
    val unknown = Hue.StreamState("", null)
    val foreign = Hue.StreamState("active", "foreign")
    val ours = Hue.StreamState("active", "ours")
    check(inactive.idle && !inactive.ownedBy("ours"))
    check(!unknown.idle && !unknown.ownedBy("ours"))
    check(!foreign.idle && !foreign.ownedBy("ours"))
    check(!ours.ownedBy(null) && !ours.ownedBy("") && ours.ownedBy("ours"))
    check(runCatching { Hue.Resp(400, """{"data":[],"errors":[]}""").clipData() }.isFailure)
    check(runCatching { Hue.Resp(200, """{"data":[],"errors":[{"description":"busy"}]}""").clipData() }.isFailure)
    check(runCatching { Hue.Resp(200, "{}").clipData() }.isFailure)
    check(Hue.Resp(200, """{"data":[{"rid":"area"}],"errors":[]}""").clipData().length() == 1)

    val expected = expectedZones(JSONObject("""{"left":1,"right":1,"top":1}"""))
    val black = parseLayer(JSONObject("""{"left":{"0":{"r":0,"g":0,"b":0}},"right":{"0":{"r":0,"g":0,"b":0}},"top":{"0":{"r":0,"g":0,"b":0}}}"""))
    check(black.keys.containsAll(expected) && black.values.all { it.all { c -> c == 0f } })
    val partial = parseLayer(JSONObject("""{"left":{"0":{"r":0,"g":0,"b":0}}}"""))
    check(!partial.keys.containsAll(expected))
    check(runCatching { parseLayer(JSONObject("{}")) }.isFailure)
    check(runCatching { parseLayer(JSONObject("""{"top":{"0":{"r":999,"g":0,"b":0}}}""")) }.isFailure)
    check(runCatching { parseLayer(JSONObject("""{"top":{"0":{"r":"0","g":0,"b":0}}}""")) }.isFailure)
    check(ColourFrame(black, 1000).isFresh(1000))
    check(ColourFrame(black, 1000).isFresh(3000))
    check(!ColourFrame(black, 1000).isFresh(3001))
    check(!ColourFrame(black, 1000).isFresh(999))
    println("Lifecycle policy and frame parser fixtures passed")
}
