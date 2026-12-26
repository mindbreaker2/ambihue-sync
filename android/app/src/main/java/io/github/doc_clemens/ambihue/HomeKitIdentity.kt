package io.github.doc_clemens.ambihue

import android.content.Context
import android.util.Base64
import io.github.hapjava.server.HomekitAuthInfo
import io.github.hapjava.server.impl.HomekitServer
import java.math.BigInteger
import java.security.SecureRandom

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
