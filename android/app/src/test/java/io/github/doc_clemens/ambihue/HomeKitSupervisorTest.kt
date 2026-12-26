package io.github.doc_clemens.ambihue

import io.github.doc_clemens.ambihue.HomeKitSupervisor.Endpoint
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import javax.jmdns.impl.JmDNSImpl

class HomeKitSupervisorTest {
    private class FakeServer(val at: Endpoint) : HomeKitSupervisor.Server {
        var ok = true
        var stopped = false
        override fun healthy() = ok
        override fun stop() { stopped = true }
    }

    private val home = Endpoint("100", "192.168.1.20")
    private var endpoint: Endpoint? = home
    private var suspended = 0L
    private var launchFails = false
    private var running = false
    private val servers = ArrayList<FakeServer>()
    private val supervisor = HomeKitSupervisor(
        endpoint = { endpoint },
        suspendedMs = { suspended },
        launch = { if (launchFails) throw java.net.BindException("in use") else FakeServer(it).also(servers::add) },
        onRunning = { running = it },
    )

    private fun assertRestarted() {
        assertEquals(2, servers.size)
        assertTrue(servers[0].stopped)
        assertFalse(servers[1].stopped)
        assertEquals(endpoint, servers[1].at)
        assertTrue(running)
    }

    @Test fun healthyServerIsLeftAlone() {
        repeat(10) { supervisor.check() }
        assertEquals(1, servers.size)
        assertTrue(running)
    }

    @Test fun failedStartIsNotReportedAsRunningAndIsRetried() {
        launchFails = true
        supervisor.check()
        assertFalse(running)
        launchFails = false
        supervisor.check()
        assertTrue(running)
    }

    @Test fun newAddressRestarts() {
        supervisor.check()
        endpoint = Endpoint("100", "192.168.1.77")
        supervisor.check()
        assertRestarted()
    }

    @Test fun reconnectWithTheSameAddressRestarts() {
        supervisor.check()
        endpoint = Endpoint("101", home.ip)
        supervisor.check()
        assertRestarted()
    }

    @Test fun networkLossStopsAndReturnRestarts() {
        supervisor.check()
        endpoint = null
        supervisor.check()
        assertFalse(running)
        endpoint = home
        supervisor.check()
        assertRestarted()
    }

    @Test fun wakingFromStandbyRestartsOnce() {
        supervisor.check()
        suspended = 3_600_000
        repeat(3) { supervisor.check() }
        assertRestarted()
    }

    @Test fun oneFailedProbeIsToleratedTwoRestart() {
        supervisor.check()
        servers[0].ok = false
        supervisor.check()
        assertEquals(1, servers.size)
        supervisor.check()
        assertRestarted()
    }

    @Test fun stopEndsTheServer() {
        supervisor.check()
        supervisor.stop()
        assertTrue(servers[0].stopped)
        assertFalse(running)
    }

    // ---- with the real HAP server and mDNS responder, on loopback only
    private val real = ArrayList<HomeKitServer>()
    private val port = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { it.localPort }
    private fun launchReal() = HomeKitServer.launch("127.0.0.1", TestAuthInfo(), TestSwitch(), "0.0.0", port).also(real::add)
    private fun reachable() = runCatching { Socket().use { it.connect(InetSocketAddress("127.0.0.1", port), 1000) } }.isSuccess

    @After fun cleanUp() = real.forEach { it.stop() }

    @Test fun realServerIsHealthyUntilStoppedAndCanBeReplaced() {
        val first = launchReal()
        assertTrue(first.healthy())
        first.stop()
        assertFalse(first.healthy())
        assertFalse(reachable())
        assertTrue(launchReal().healthy())
        assertTrue(reachable())
    }

    @Test fun realServerReportsAnOccupiedPortAsFailure() {
        ServerSocket(port, 1, InetAddress.getByName("127.0.0.1")).use {
            assertTrue(runCatching { launchReal() }.isFailure)
        }
    }

    private fun serverThreads() = Thread.getAllStackTraces().keys.map { it.name }
        .filter { "EventExecutorGroup" in it || "EventLoopGroup" in it || "JmDNS" in it || "SocketListener" in it || "recover" in it }

    private fun assertNoServerThreads() {
        val end = System.currentTimeMillis() + 10_000
        while (serverThreads().isNotEmpty() && System.currentTimeMillis() < end) Thread.sleep(100)
        assertEquals(emptyList<String>(), serverThreads())
    }

    @Test fun replacedServersLeaveNoThreadsBehind() {
        repeat(3) { launchReal().also { s -> Socket("127.0.0.1", port).use { s.healthy() } }.stop() }
        assertNoServerThreads()
    }

    /** What happens on a Wi-Fi cut: JmDNS hits an I/O error and goes into its own recovery. */
    @Test fun mdnsFailureIsDetectedAndCleanedUp() {
        val server = launchReal()
        val mdns = HomeKitServer::class.java.getDeclaredField("mdns").apply { isAccessible = true }.get(server) as JmDNSImpl
        mdns.recover()
        Thread.sleep(200)
        assertFalse(server.healthy())
        server.stop()
        assertNoServerThreads()
    }
}
