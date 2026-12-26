package io.github.doc_clemens.ambihue

import io.github.hapjava.accessories.HomekitAccessory
import io.github.hapjava.server.HomekitAccessoryCategories
import io.github.hapjava.server.HomekitAuthInfo
import io.github.hapjava.server.impl.HomekitRoot
import io.github.hapjava.server.impl.HomekitServer
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.TimeUnit
import javax.jmdns.JmDNS
import javax.jmdns.impl.JmDNSImpl

/** One HAP server plus its mDNS announcement, both tied to [ip]. Never reused: a new address needs a new one. */
class HomeKitServer private constructor(private val ip: InetAddress, private val port: Int, private val mdns: JmDNS) :
    HomeKitSupervisor.Server {
    private val http = HomekitServer(mdns, port, 2)
    private var root: HomekitRoot? = null
    @Volatile private var mdnsFailed = false

    private fun start(identity: HomekitAuthInfo, accessory: HomekitAccessory, version: String) {
        mdns.delegate = JmDNS.Delegate { _, _ -> mdnsFailed = true }
        val r = http.createBridge(identity, NAME, HomekitAccessoryCategories.BRIDGES, "AmbiHue", NAME, "ambihue-sync", version, "1")
        root = r
        r.addAccessory(accessory)
        r.startAsync().get(START_TIMEOUT_S, TimeUnit.SECONDS)
        check((mdns as? JmDNSImpl)?.waitForAnnounced(ANNOUNCE_TIMEOUT_MS) != false) { "mDNS announcement failed" }
    }

    /** Accepts connections and is still announced, i.e. an iPhone can find and reach it. */
    override fun healthy(): Boolean = !mdnsFailed && (mdns as? JmDNSImpl)?.isAnnounced != false &&
        runCatching { Socket().use { it.connect(InetSocketAddress(ip, port), 2000) } }.isSuccess

    override fun stop() {
        runCatching { root?.stop() ?: http.stop() }
        runCatching { closeMdns() }
    }

    /**
     * JmDNS ignores close() while it is recovering from a network error, and would then either come back with the
     * old address or stay half dead with its socket and threads. Wait for the outcome, then end it for certain.
     */
    private fun closeMdns() {
        val impl = mdns as? JmDNSImpl
        val recovering = impl != null && (impl.isCanceling || impl.isCanceled)
        mdns.close()
        if (impl == null || !recovering) return
        Thread.sleep(MDNS_RECOVERY_MS)
        mdns.close()
        impl.cancelTimer()
        impl.cancelStateTimer()
        impl.socket?.close()
    }

    companion object {
        const val NAME = "AmbiHue Sync"
        const val PORT = 51827
        private const val START_TIMEOUT_S = 20L
        /** Probing and announcing take about 6 s. */
        private const val ANNOUNCE_TIMEOUT_MS = 15_000L
        /** JmDNS gives its own recovery 5 s. */
        private const val MDNS_RECOVERY_MS = 6000L

        /** Returns once the server is reachable and announced; cleans up and throws otherwise. */
        fun launch(ip: String, identity: HomekitAuthInfo, accessory: HomekitAccessory, version: String, port: Int = PORT): HomeKitServer {
            val address = InetAddress.getByName(ip)
            val server = HomeKitServer(address, port, JmDNS.create(address))
            try {
                server.start(identity, accessory, version)
                return server
            } catch (e: Throwable) {
                server.stop()
                throw e
            }
        }
    }
}
