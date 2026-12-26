package io.github.doc_clemens.ambihue

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.wifi.WifiManager
import android.os.SystemClock
import android.util.Log
import io.github.hapjava.accessories.SwitchAccessory
import io.github.hapjava.characteristics.HomekitCharacteristicChangeCallback
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Apple Home integration: publishes the sync switch and keeps it reachable for as long as the service runs. */
class HomeKitControl(private val context: Context) {
    private val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName
        ?.substringBefore('-')?.takeIf { it.matches(Regex("\\d+\\.\\d+\\.\\d+")) } ?: "0.0.0"
    private val accessory = SyncAccessory(context, version)
    private val pending = AtomicBoolean(false)
    private val executor = Executors.newSingleThreadScheduledExecutor()
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    /** Without this lock Wi-Fi drops the multicast queries iPhones use to find the bridge. */
    private val multicast = context.getSystemService(WifiManager::class.java)
        ?.createMulticastLock("ambihue-homekit")?.apply { setReferenceCounted(false) }

    private val supervisor = HomeKitSupervisor(
        endpoint = {
            WebConfig.localIp()?.let { HomeKitSupervisor.Endpoint(connectivity.activeNetwork?.toString() ?: "none", it) }
        },
        suspendedMs = { SystemClock.elapsedRealtime() - SystemClock.uptimeMillis() },
        launch = { HomeKitServer.launch(it.ip, HomeKitIdentity(context), accessory, version) },
        onRunning = { started = it },
        log = { message, error -> if (error == null) Log.i(TAG, message) else Log.w(TAG, message, error) },
    )

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = check()
        override fun onLost(network: Network) = check()
        override fun onLinkPropertiesChanged(network: Network, properties: LinkProperties) = check()
    }

    fun start() {
        runCatching { multicast?.acquire() }
        executor.scheduleWithFixedDelay({ checkNow() }, 0, 15, TimeUnit.SECONDS)
        runCatching { connectivity.registerDefaultNetworkCallback(networkCallback) }
            .onFailure { Log.w(TAG, "no network callback, checking every 15 s only", it) }
    }

    /**
     * Something may have changed (network, wake-up, app opened): verify soon instead of at the next interval.
     * A reconnect fires several events; wait until it settles so the server is not started on a dying network.
     */
    fun check() {
        if (!pending.compareAndSet(false, true)) return
        runCatching { executor.schedule({ pending.set(false); checkNow() }, 2, TimeUnit.SECONDS) }
    }

    // an exception escaping from the scheduled task would cancel all future checks
    private fun checkNow() { runCatching { supervisor.check() }.onFailure { Log.w(TAG, "HomeKit check failed", it) } }

    /** The sync mode changed: tell the Home app. */
    fun changed() { runCatching { executor.execute { accessory.changed() } } }

    fun stop() {
        runCatching { connectivity.unregisterNetworkCallback(networkCallback) }
        executor.execute { supervisor.stop(); runCatching { multicast?.release() } }
        executor.shutdown()
    }

    companion object {
        private const val TAG = "AmbiHue"
        /** True only while the bridge is really up and announced. */
        @Volatile var started = false
            private set
    }
}

private class SyncAccessory(private val context: Context, private val version: String) : SwitchAccessory {
    @Volatile private var callback: HomekitCharacteristicChangeCallback? = null
    override fun getId() = 2
    override fun getName() = CompletableFuture.completedFuture("AmbiHue Sync")
    override fun getSerialNumber() = CompletableFuture.completedFuture("ambihue-switch")
    override fun getModel() = CompletableFuture.completedFuture("AmbiHue Sync")
    override fun getManufacturer() = CompletableFuture.completedFuture("AmbiHue")
    override fun getFirmwareRevision() = CompletableFuture.completedFuture(version)
    override fun identify() { }
    override fun getSwitchState() = CompletableFuture.completedFuture(Prefs(context).mode != "off")
    override fun setSwitchState(state: Boolean): CompletableFuture<Void> {
        Prefs(context).setSyncEnabled(state)
        return CompletableFuture.completedFuture(null)
    }
    override fun subscribeSwitchState(callback: HomekitCharacteristicChangeCallback) { this.callback = callback }
    override fun unsubscribeSwitchState() { callback = null }
    fun changed() { runCatching { callback?.changed() } }
}
