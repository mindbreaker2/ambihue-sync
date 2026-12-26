package io.github.doc_clemens.ambihue

/**
 * Keeps exactly one working HomeKit server alive. HAP and mDNS are bound to one network and one address, so
 * both silently die when the TV sleeps, loses Wi-Fi or gets another address. [check] compares the running server with
 * the current situation and replaces it when they no longer match. Call it regularly and after every event that
 * may matter; it does nothing while all is well. The pairing is stored separately and survives a replacement.
 */
class HomeKitSupervisor(
    private val endpoint: () -> Endpoint?,
    private val suspendedMs: () -> Long,
    private val launch: (Endpoint) -> Server,
    private val onRunning: (Boolean) -> Unit = {},
    private val log: (String, Throwable?) -> Unit = { _, _ -> },
) {
    /** [network] changes on every reconnect, even if the TV gets the same [ip] again. */
    data class Endpoint(val network: String, val ip: String)

    interface Server {
        fun healthy(): Boolean
        fun stop()
    }

    private var server: Server? = null
    private var boundTo: Endpoint? = null
    private var suspendedAtCheck = 0L
    private var failures = 0

    @Synchronized fun check() {
        val now = endpoint()
        val suspended = suspendedMs()
        val slept = suspended - suspendedAtCheck > SLEEP_TOLERANCE_MS
        suspendedAtCheck = suspended
        server?.let { s ->
            failures = if (runCatching { s.healthy() }.getOrDefault(false)) 0 else failures + 1
            val reason = when {
                now == null -> "network lost"
                now != boundTo -> "network changed"
                slept -> "TV was asleep"
                failures >= MAX_FAILURES -> "not responding"
                else -> return
            }
            log("HomeKit restart: $reason", null)
            stop()
        }
        if (now == null) return
        try {
            server = launch(now)
            boundTo = now
            onRunning(true)
            log("HomeKit ready", null)
        } catch (e: Exception) {
            log("HomeKit start failed, will retry", e)
        } catch (e: LinkageError) {
            log("HomeKit library unavailable", e)
        }
    }

    @Synchronized fun stop() {
        val s = server ?: return
        server = null; boundTo = null; failures = 0
        onRunning(false)
        runCatching { s.stop() }.onFailure { log("HomeKit stop failed", it) }
    }

    companion object {
        const val SLEEP_TOLERANCE_MS = 5000L
        /** One failed probe may be a hiccup (mDNS renewing its records). */
        const val MAX_FAILURES = 2
    }
}
