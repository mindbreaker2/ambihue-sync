package io.github.doc_clemens.ambihue

import android.content.Context
import android.net.wifi.WifiManager
import android.util.Base64
import android.util.Log
import io.github.hapjava.accessories.SwitchAccessory
import io.github.hapjava.characteristics.HomekitCharacteristicChangeCallback
import io.github.hapjava.server.HomekitAccessoryCategories
import io.github.hapjava.server.HomekitAuthInfo
import io.github.hapjava.server.impl.HomekitRoot
import io.github.hapjava.server.impl.HomekitServer
import java.math.BigInteger
import java.net.InetAddress
import java.security.SecureRandom
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/** HomeKit identity and paired controllers survive service and device restarts. */
class HomeKitIdentity(context: Context) : HomekitAuthInfo {
    private val store = context.getSharedPreferences("homekit_identity", Context.MODE_PRIVATE)
    private fun encode(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
    private fun decode(s: String) = Base64.decode(s, Base64.NO_WRAP)
    private fun save(k: String, v: String): String {
        check(store.edit().putString(k, v).commit())
        return v
    }
    private val pin = store.getString("pin", null) ?: run {
        val random = SecureRandom()
        var candidate: String
        do {
            val n = random.nextInt(100_000_000)
            val digits = n.toString().padStart(8, '0')
            candidate = digits.substring(0, 3) + "-" + digits.substring(3, 5) + "-" + digits.substring(5)
        } while (candidate.replace("-", "").toSet().size == 1 || candidate == "123-45-678" || candidate == "876-54-321")
        save("pin", candidate)
    }
    private val mac = store.getString("mac", null) ?: save("mac", HomekitServer.generateMac().split(":").joinToString(":") { it.padStart(2, '0').uppercase() })
    private val salt = store.getString("salt", null)?.let { BigInteger(it) }
        ?: BigInteger(save("salt", HomekitServer.generateSalt().toString()))
    private val key = store.getString("key", null)?.let { decode(it) }
        ?: HomekitServer.generateKey().also { save("key", encode(it)) }
    private val setupId = store.getString("setupId", null) ?: save("setupId", buildString {
        val chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
        repeat(4) { append(chars[SecureRandom().nextInt(chars.length)]) }
    })
    override fun getPin() = pin
    override fun getMac() = mac
    override fun getSalt() = salt
    override fun getPrivateKey() = key.copyOf()
    override fun getSetupId() = setupId
    private fun userKey(username: String) = "user:" + encode(username.toByteArray(Charsets.UTF_8))
    override fun createUser(username: String, publicKey: ByteArray, isAdmin: Boolean) {
        check(store.edit().putString(userKey(username), encode(publicKey)).putBoolean("admin:" + userKey(username), isAdmin).commit())
    }
    override fun removeUser(username: String) {
        check(store.edit().remove(userKey(username)).remove("admin:" + userKey(username)).commit())
    }
    override fun listUsers(): Collection<String> = store.all.keys.filter { it.startsWith("user:") }
        .map { String(decode(it.removePrefix("user:")), Charsets.UTF_8) }
    override fun getUserPublicKey(username: String): ByteArray? = store.getString(userKey(username), null)?.let { decode(it) }
    override fun userIsAdmin(username: String) = store.getBoolean("admin:" + userKey(username), false)
    override fun hasUser() = listUsers().isNotEmpty()
}

private fun firmwareVersion(context: Context): String =
    context.packageManager.getPackageInfo(context.packageName, 0).versionName
        ?.substringBefore("-")?.takeIf { it.matches(Regex("[0-9]+\\.[0-9]+\\.[0-9]+")) } ?: "0.0.0"

class HomeKitControl(private val context: Context) {
    private var server: HomekitServer? = null
    private var root: HomekitRoot? = null
    private var lock: WifiManager.MulticastLock? = null
    private val accessory = SyncAccessory(context)
    @Synchronized fun start() {
        if (started) return
        try {
            val ip = WebConfig.localIp() ?: error("No local network address")
            val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            lock = wifi?.createMulticastLock("ambihue-homekit")?.apply { setReferenceCounted(false); acquire() }
            val host = InetAddress.getByName(ip)
            val s = HomekitServer(host, 51827, 2)
            server = s
            val r = s.createBridge(HomeKitIdentity(context), "AmbiHue Sync", HomekitAccessoryCategories.BRIDGES,
                "AmbiHue", "AmbiHue Sync", "ambihue-sync", firmwareVersion(context), "1")
            root = r
            r.addAccessory(accessory)
            r.startAsync().get(15, TimeUnit.SECONDS)
            started = true
            Log.i("AmbiHue", "HomeKit ready")
        } catch (e: Exception) {
            Log.w("AmbiHue", "HomeKit startup failed: " + e.javaClass.simpleName)
            stop()
        } catch (e: LinkageError) {
            Log.w("AmbiHue", "HomeKit library unavailable: " + e.javaClass.simpleName)
            stop()
        }
    }
    fun changed() = accessory.changed()
    companion object {
        @Volatile var started = false
            private set
        fun pairingPinForTv(context: Context): String? {
            if (!started) return null
            val store = context.getSharedPreferences("homekit_identity", Context.MODE_PRIVATE)
            if (store.all.keys.any { it.startsWith("user:") }) return null
            return store.getString("pin", null)
        }
    }
    @Synchronized fun stop() {
        started = false
        runCatching { root?.stop() }; root = null
        runCatching { server?.stop() }; server = null
        runCatching { if (lock?.isHeld == true) lock?.release() }; lock = null
    }
}

private class SyncAccessory(private val context: Context) : SwitchAccessory {
    @Volatile private var callback: HomekitCharacteristicChangeCallback? = null
    override fun getId() = 2
    override fun getName() = CompletableFuture.completedFuture("AmbiHue Sync")
    override fun getSerialNumber() = CompletableFuture.completedFuture("ambihue-switch")
    override fun getModel() = CompletableFuture.completedFuture("AmbiHue Sync")
    override fun getManufacturer() = CompletableFuture.completedFuture("AmbiHue")
    override fun getFirmwareRevision() = CompletableFuture.completedFuture(firmwareVersion(context))
    override fun identify() { }
    override fun getSwitchState() = CompletableFuture.completedFuture(Prefs(context).mode != "off")
    override fun setSwitchState(state: Boolean): CompletableFuture<Void> {
        Prefs(context).apply { if (state && mode == "off") mode = lastActiveMode else if (!state && mode != "off") mode = "off" }
        return CompletableFuture.completedFuture(null)
    }
    override fun subscribeSwitchState(callback: HomekitCharacteristicChangeCallback) { this.callback = callback }
    override fun unsubscribeSwitchState() { callback = null }
    fun changed() { runCatching { callback?.changed() } }
}
