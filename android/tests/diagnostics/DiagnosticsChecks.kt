package io.github.doc_clemens.ambihue

fun main() {
    val policy = FrameSourcePolicy()
    val black = mapOf("left" to 0 to floatArrayOf(0f, 0f, 0f))
    val white = mapOf("left" to 0 to floatArrayOf(1f, 1f, 1f))
    val calls = mutableListOf<FrameSource>()
    fun read(s: FrameSource, ms: Long, processed: Map<Zone, FloatArray>?): Pair<FrameSource, Map<Zone, FloatArray>>? {
        calls.clear()
        return policy.read(s, ms) { requested ->
            calls += requested
            if (requested == FrameSource.PROCESSED) processed else white
        }
    }
    check(read(FrameSource.AUTO, 1000, black)?.first == FrameSource.PROCESSED)
    check(calls == listOf(FrameSource.PROCESSED, FrameSource.MEASURED)) // first black is not missing
    check(read(FrameSource.AUTO, 1100, null)?.first == FrameSource.MEASURED)
    check(calls == listOf(FrameSource.PROCESSED, FrameSource.MEASURED))
    check(read(FrameSource.AUTO, 1200, black)?.first == FrameSource.MEASURED)
    check(calls == listOf(FrameSource.MEASURED))
    check(read(FrameSource.AUTO, 4100, black)?.first == FrameSource.PROCESSED)
    check(read(FrameSource.PROCESSED, 4200, null) == null)
    check(calls == listOf(FrameSource.PROCESSED)) // never silently substitute
    check(read(FrameSource.MEASURED, 4300, black)?.first == FrameSource.MEASURED)
    check(calls == listOf(FrameSource.MEASURED))
    check(read(FrameSource.AUTO, 4400, black)?.first == FrameSource.PROCESSED)
    check(read(FrameSource.AUTO, 4750, black)?.first == FrameSource.PROCESSED)
    check(read(FrameSource.AUTO, 5100, black)?.first == FrameSource.MEASURED)
    val darkPolicy=FrameSourcePolicy()
    repeat(10){check(darkPolicy.read(FrameSource.AUTO,it*40L){black}?.first==FrameSource.PROCESSED)}
    check(read(FrameSource.AUTO,8100,black)?.first==FrameSource.MEASURED) // re-probe without a false black flash
    check(!canStartAmbilight(false,true) && canStartAmbilight(null,true) && !canStartAmbilight(null,false))

    val metrics = DiagnosticsCollector(0)
    metrics.selected(FrameSource.AUTO)
    val map = mapOf(1 to floatArrayOf(.4f, .2f, .1f))
    val sent = mapOf(1 to floatArrayOf(.2f, .1f, .05f))
    repeat(25) { metrics.read(SourcedColourFrame(FrameSource.AUTO, FrameSource.PROCESSED, ColourFrame(black, it * 40L)), 4) }
    repeat(50) { metrics.sendSucceeded(map, sent) }
    metrics.readFailed(990); metrics.sendFailed(995)
    check(metrics.publish(499) == null)
    val snapshot = requireNotNull(metrics.publish(1000))
    check(snapshot.receivedHz == 25.0 && snapshot.changedHz == 1.0 && snapshot.sentHz == 50.0)
    check(snapshot.validReads == 25L && snapshot.repeatedReads == 24L && snapshot.successfulSends == 50L)
    check(snapshot.failedReads == 1L && snapshot.failedSends == 1L && snapshot.lastError == "stream_send_failed")
    check(snapshot.frameAgeMs == 40L && snapshot.readLatencyMs == 4L)
    check(snapshot.mapped.single().rgb == listOf(102, 51, 26))
    check(snapshot.sent.single().rgb == listOf(51, 26, 13))
    check(metrics.publish(1499) == null)
    metrics.selected(FrameSource.MEASURED)
    metrics.read(SourcedColourFrame(FrameSource.AUTO, FrameSource.PROCESSED, ColourFrame(black, 1490)), 1)
    val pending = requireNotNull(metrics.publish(1500))
    check(pending.effectiveSource == null && pending.received.isEmpty() && pending.validReads == 25L)
    check(metrics.finish().sent.isEmpty())
    check(snapshot.toJson().getJSONArray("received").length() == 1)
    check(!canStartAmbilight(null) && !canStartAmbilight(false) && canStartAmbilight(true))
    check(canContinueAmbilight(null) && !canContinueAmbilight(false) && canContinueAmbilight(true))
    val channels = org.json.JSONArray("""[
      {"channel_id":1,"members":[{"service":{"rtype":"entertainment","rid":"strip"}}]},
      {"channel_id":2,"members":[{"service":{"rtype":"entertainment","rid":"strip"}}]},
      {"channel_id":3,"members":[{"service":{"rtype":"entertainment","rid":"lamp"}}]}
    ]""")
    val lights = org.json.JSONArray("""[
      {"id":"gradient-light","owner":{"rid":"strip-owner"},"gradient":{"points_capable":5}},
      {"id":"single-light","owner":{"rid":"lamp-owner"}}
    ]""")
    val services = org.json.JSONArray("""[
      {"id":"strip","owner":{"rid":"strip-owner"}},
      {"id":"lamp","owner":{"rid":"lamp-owner"}}
    ]""")
    check(actualStreamChannels(channels) == setOf(1,2,3))
    val safe = preciseRestChannels(channels, mapOf(1 to "Strip",2 to "Strip"), mapOf("Strip" to "gradient-light"), lights, services)
    check(safe == mapOf("Strip" to setOf(1,2)))
    check(actualStreamChannels(channels) - safe.values.flatten().toSet() == setOf(3)) // missing name still streams
    check(preciseRestChannels(channels, mapOf(1 to "Strip",2 to "Strip",3 to "Strip"), mapOf("Strip" to "gradient-light"),lights,services).isEmpty())
    check(preciseRestChannels(channels, mapOf(1 to "Strip",2 to "Strip"), mapOf("Strip" to "single-light"),lights,services).isEmpty())
    check(preciseRestChannels(channels, mapOf(1 to "Strip"), mapOf("Strip" to "gradient-light"),lights,services).isEmpty())
    check(preciseRestChannels(channels, mapOf(1 to "Strip",2 to "Strip"), mapOf("Strip" to "gradient-light"),lights,org.json.JSONArray()).isEmpty())

    val grouped = org.json.JSONArray(channels.toString())
    grouped.getJSONObject(0).getJSONArray("members").put(org.json.JSONObject("""{"service":{"rtype":"entertainment","rid":"lamp"}}"""))
    check(preciseRestChannels(grouped, mapOf(1 to "Strip",2 to "Strip"), mapOf("Strip" to "gradient-light"),lights,services).isEmpty())
    check(runCatching { actualStreamChannels(org.json.JSONArray("""[{"channel_id":1},{"channel_id":1}]""")) }.isFailure)
    check(runCatching { actualStreamChannels(org.json.JSONArray("""[{"channel_id":1.5}]""")) }.isFailure)

    val cache = GradientPayloadCache()
    check(cache.attempt("A") { false } == GradientResult.FAILED)
    check(cache.attempt("A") { error("mock failure") } == GradientResult.FAILED)
    check(cache.attempt("A") { true } == GradientResult.SENT)
    check(cache.attempt("A") { error("must skip") } == GradientResult.SKIPPED)
    check(cache.attempt("B") { false } == GradientResult.FAILED)
    check(cache.attempt("A") { true } == GradientResult.SENT)
    check(cache.attempt("B") { false } == GradientResult.FAILED)
    check(cache.attempt("B") { true } == GradientResult.SENT)
    println("Diagnostics checks passed")
}
