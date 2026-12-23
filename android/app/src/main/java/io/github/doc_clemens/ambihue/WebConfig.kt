package io.github.doc_clemens.ambihue

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import kotlin.concurrent.thread
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.RejectedExecutionException

/**
 * Phone setup & settings: a small web app served by the TV on http://<tv-ip>:8100/.
 * The page itself is static (assets/web/index.html); everything else goes through a JSON API
 * that only answers requests carrying the token from the QR code shown on the TV.
 */
class WebConfig(private val ctx: Context, private val prefs: Prefs) {
    @Volatile private var server: ServerSocket? = null
    private val workers = ThreadPoolExecutor(4,4,0L,TimeUnit.MILLISECONDS,ArrayBlockingQueue<Runnable>(8)) { r ->
        Thread(r,"ambihue-http").apply { isDaemon=true }
    }
    @Volatile private var tvPending: Pair<JointSpace, JointSpace.Pending>? = null

    fun start() {
        thread(name = "ambihue-web", isDaemon = true) {
            runCatching {
                val s = ServerSocket(PORT); server = s
                while (!s.isClosed) {
                    val c = runCatching { s.accept() }.getOrNull() ?: break
                    try { workers.execute(SocketJob(c)) } catch (_: RejectedExecutionException) { runCatching { c.close() } }
                }
            }
        }
    }

    private inner class SocketJob(val socket: Socket): Runnable {
        override fun run() { socket.use { runCatching { handle(it) } } }
    }
    fun stop() {
        runCatching { server?.close() }
        workers.shutdownNow().forEach { (it as? SocketJob)?.socket?.let { socket -> runCatching { socket.close() } } }
    }

    // ------------------------------------------------------------------ HTTP
    private class Req(val method: String, val path: String, val query: Map<String, String>, val headers: Map<String, String>, val raw: ByteArray) {
        val body: String get() = String(raw, Charsets.UTF_8)
        fun json(): JSONObject = runCatching { JSONObject(body) }.getOrDefault(JSONObject())
    }

    private fun readLine(ins: java.io.InputStream): String? {
        val b = java.io.ByteArrayOutputStream()
        while (true) {
            val c = ins.read()
            if (c < 0) return null
            if (c == '\n'.code) return b.toString("UTF-8").trimEnd('\r')
            b.write(c)
            if (b.size() > 4096) return null
        }
    }

    private fun handle(c: Socket) {
        c.soTimeout = 5000
        val ins = java.io.BufferedInputStream(c.getInputStream())
        val first = readLine(ins) ?: return
        val parts = first.split(" ")
        require(parts.size==3 && parts[0] in setOf("GET","POST") && parts[2] in setOf("HTTP/1.1","HTTP/1.0"))
        val target=parts[1]
        require(target.startsWith("/") && !target.startsWith("//"))
        val path=target.substringBefore('?')
        val headers=HashMap<String,String>()
        var total=first.length
        while(true) {
            val l=readLine(ins) ?: return
            total+=l.length+2
            require(total<=16384 && headers.size<64)
            if(l.isEmpty()) break
            require(':' in l)
            val key=l.substringBefore(':').trim().lowercase()
            require(key.matches(Regex("[a-z0-9-]+")) && !headers.containsKey(key))
            headers[key]=l.substringAfter(':').trim()
        }
        // Reject unsupported framing and authenticate before allocating API body.
        require(!headers.containsKey("transfer-encoding"))
        val len=headers["content-length"]?.let {
            require(it.matches(Regex("[0-9]{1,6}")))
            it.toInt().also { n -> require(n in 0..65536) }
        } ?: 0
        val pairs=target.substringAfter('?', "").split('&').filter { '=' in it }
        val query=HashMap<String,String>()
        for (pair in pairs) {
            val key=URLDecoder.decode(pair.substringBefore('='),"UTF-8")
            require(!query.containsKey(key))
            query[key]=URLDecoder.decode(pair.substringAfter('='),"UTF-8")
        }
        if(!path.startsWith("/api/")) {
            require(parts[0]=="GET" && len==0)
            val html = ctx.assets.open("web/index.html").use { it.readBytes() }
            return reply(c,200,html,"text/html; charset=utf-8")
        }
        val token=headers["x-token"] ?: query["t"]
        if(token!=prefs.webToken) return replyJson(c,403,JSONObject().put("error","token"))
        require(parts[0]!="GET" || len==0)
        val buf=ByteArray(len); var read=0
        while(read<len) {
            val n=ins.read(buf,read,len-read)
            require(n>0) { "truncated request" }
            read+=n
        }
        val req=Req(parts[0],path,query,headers,buf)
        val out = runCatching { api(req) }.getOrElse { JSONObject().put("ok", false).put("error", it.message ?: it.javaClass.simpleName) }
        replyJson(c, 200, out)
    }

    private fun reply(c: Socket, code: Int, body: ByteArray, type: String) {
        val status = when (code) { 200 -> "200 OK"; 403 -> "403 Forbidden"; else -> "$code" }
        c.getOutputStream().apply {
            write(("HTTP/1.1 $status\r\nContent-Type: $type\r\nCache-Control: no-store\r\n" +
                "Content-Length: ${body.size}\r\nConnection: close\r\n\r\n").toByteArray())
            write(body); flush()
        }
    }

    private fun replyJson(c: Socket, code: Int, j: JSONObject) = reply(c, code, j.toString().toByteArray(), "application/json")

    // ------------------------------------------------------------------ API
    private fun hue() = Hue(prefs.bridgeIp ?: throw IllegalStateException("bridge not paired"), prefs.appKey)

    private fun api(r: Req): JSONObject = when (r.path) {
        "/api/state" -> state()

        "/api/hue/discover" -> {
            val ip = prefs.bridgeIp ?: Hue.discover(ctx)
            JSONObject().put("ok", ip != null).put("ip", ip)
        }

        "/api/hue/pair" -> {
            val ip = r.json().optString("ip").ifEmpty { prefs.bridgeIp ?: throw IllegalStateException("no bridge ip") }
            val res = Hue(ip).tryPair()
            if (res != null) {
                prefs.bridgeIp = ip; prefs.appKey = res.first; prefs.clientKey = res.second
                prefs.areaId = null; prefs.areaName = null
            }
            JSONObject().put("ok", res != null)
        }

        "/api/areas" -> {
            val hue = hue()
            val arr = JSONArray()
            for (a in hue.areas()) {
                val names = runCatching { hue.channelNames(a).values.distinct() }.getOrDefault(emptyList())
                arr.put(JSONObject().put("id", a.id).put("name", a.name).put("channels", a.channels.length()).put("lights", JSONArray(names)))
            }
            JSONObject().put("ok", true).put("areas", arr)
        }

        "/api/room" -> {
            // The sofa describes only the on-screen room illustration. No bridge
            // access, pairing credentials or lamp position are changed here.
            when (r.method) {
                "GET" -> JSONObject().put("ok", true).put("sofaType", prefs.sofaType)
                "POST" -> {
                    require(r.raw.size in 1..512) { "invalid room request" }
                    val j = JSONObject(r.body)
                    require(j.keys().asSequence().toSet() == setOf("sofaType") &&
                        j.opt("sofaType") is String) { "invalid room setting" }
                    prefs.sofaType = j.getString("sofaType")
                    JSONObject().put("ok", true).put("sofaType", prefs.sofaType)
                }
                else -> throw IllegalArgumentException("method not allowed")
            }
        }

        "/api/profiles" -> {
            require(r.method == "GET") { "method not allowed" }
            prefs.profiles().toJson().put("ok",true)
        }
        "/api/profiles/select" -> {
            require(r.method == "POST" && r.raw.size in 1..512) { "invalid profile request" }
            val j=JSONObject(r.body)
            require(j.keys().asSequence().toSet()==setOf("active") && j.opt("active") is String) { "invalid profile request" }
            prefs.selectProfile(ProfileId.parse(j.getString("active"))).toJson().put("ok",true)
        }
        "/api/profiles/update" -> {
            require(r.method == "POST" && r.raw.size in 1..1024) { "invalid profile request" }
            val j=JSONObject(r.body)
            val id=ProfileId.parse(j.opt("profile") as? String ?: throw IllegalArgumentException("invalid profile"))
            j.remove("profile")
            prefs.updateProfile(SyncProfile.parse(id,j)).toJson().put("ok",true)
        }
        "/api/diagnostics" -> {
            require(r.method == "GET") { "method not allowed" }
            SyncService.diagnostics.get().toJson().put("ok",true)
        }
        "/api/positions", "/api/calibrations" -> {
            val hue = hue()
            val a = hue.areas().firstOrNull { it.id == prefs.areaId } ?: throw IllegalStateException("no area")
            when (r.method) {
                "GET" -> JSONObject().put("ok", true).put("areaId", a.id).put("sofaType", prefs.sofaType)
                    .put("channels", JSONArray().apply { PositionOverrides.list(hue, a, prefs).forEach { put(it.toJson()) } })
                "POST" -> {
                    require(r.raw.size in 1..4096) { "invalid position request" }
                    val j = JSONObject(r.body)
                    val isCalibration = r.path == "/api/calibrations"
                    val wanted = setOf("areaId","channelId","bindingTag") + if(isCalibration) setOf("intensity","reactivity") else setOf("x","z")
                    require(j.keys().asSequence().toSet() == wanted &&
                        j.opt("areaId") is String && j.getString("areaId") == a.id) { "area changed or invalid request" }
                    val id = j.opt("channelId") as? Number ?: throw IllegalArgumentException("invalid channel")
                    require(id.toDouble() == id.toInt().toDouble() && id.toInt() in 0..255) { "invalid channel" }
                    val tag = bindingTag(j)
                    if(isCalibration) {
                        val i=j.opt("intensity") as? Number ?: throw IllegalArgumentException("invalid intensity")
                        val re=j.opt("reactivity") as? Number ?: throw IllegalArgumentException("invalid reactivity")
                        PositionOverrides.saveCalibration(hue,a,prefs,id.toInt(),LampCalibration.parse(i,re),tag)
                    } else {
                        val x=j.opt("x") as? Number ?: throw IllegalArgumentException("invalid x")
                        val z=j.opt("z") as? Number ?: throw IllegalArgumentException("invalid z")
                        PositionOverrides.save(hue,a,prefs,id.toInt(),x.toDouble(),z.toDouble(),tag)
                    }
                    JSONObject().put("ok", true)
                }
                else -> throw IllegalArgumentException("method not allowed")
            }
        }

        "/api/positions/reset", "/api/calibrations/reset" -> {
            require(r.method == "POST" && r.raw.size in 1..4096) { "invalid reset request" }
            val j = JSONObject(r.body)
            val hue = hue()
            val a = hue.areas().firstOrNull { it.id == prefs.areaId } ?: throw IllegalStateException("no area")
            require(j.keys().asSequence().toSet() == setOf("areaId", "channelId","bindingTag") &&
                j.opt("areaId") is String && j.getString("areaId") == a.id) { "area changed or invalid request" }
            val id = j.opt("channelId") as? Number ?: throw IllegalArgumentException("invalid channel")
            require(id.toDouble() == id.toInt().toDouble()) { "invalid channel" }
            PositionOverrides.requireBinding(hue,a,prefs,id.toInt(),bindingTag(j))
            if(r.path=="/api/calibrations/reset") PositionOverrides.resetCalibration(a,prefs,id.toInt())
            else PositionOverrides.reset(a,prefs,id.toInt())
            JSONObject().put("ok", true)
        }

        "/api/strips" -> {
            val hue = hue()
            val a = hue.areas().firstOrNull { it.id == prefs.areaId } ?: throw IllegalStateException("no area")
            val strips = Strips.candidates(hue, a)
            JSONObject().put("ok", true).put("strips", Strips.toJson(strips, prefs.lights))
                .put("tv", JSONObject().put("model", TvInfo.model ?: JSONObject.NULL).put("inch", TvInfo.diagonalInch ?: JSONObject.NULL)
                    .put("widthCm", prefs.tvWidthCm).put("auto", prefs.tvWidthAuto))
        }

        "/api/area" -> {
            val id = r.json().getString("id")
            val hue = hue()
            val a = hue.areas().firstOrNull { it.id == id } ?: throw IllegalStateException("area not found")
            prefs.areaId = a.id; prefs.areaName = a.name
            runCatching { SyncService.knownLights.set(hue.channelNames(a).values.distinct()) }
            JSONObject().put("ok", true)
        }

        "/api/tv/request" -> tvRequest()

        "/api/tv/grant" -> {
            val (js, p) = tvPending ?: throw IllegalStateException("no pairing in progress")
            val ok = js.pairGrant(p, r.json().getString("pin").trim())
            if (ok) { prefs.tvHost = js.host; prefs.tvUser = js.user; prefs.tvPass = js.pass; tvPending = null }
            JSONObject().put("ok", ok)
        }

        "/api/settings" -> {
            require(r.method=="POST") { "method not allowed" }
            val j = r.json()
            if (j.has("mode")) j.getString("mode").let { if (it in setOf("ambilight", "always", "off")) prefs.mode = it }
            if (j.has("smoothingMs") || j.has("brightness") || j.has("saturation"))
                prefs.patchActiveProfile(
                    smoothingMs = if(j.has("smoothingMs")) j.getInt("smoothingMs").coerceIn(0,3000) else null,
                    brightness = if(j.has("brightness")) j.getDouble("brightness").toFloat().coerceIn(0.05f,1f) else null,
                    saturation = if(j.has("saturation")) j.getDouble("saturation").toFloat().coerceIn(0f,2f) else null)
            if (j.has("stripMode")) j.getString("stripMode").let { if (it in setOf("fast", "precise")) prefs.stripMode = it }
            if (j.has("tvWidthCm")) prefs.tvWidthCm = j.getInt("tvWidthCm").let { if (it <= 0) 0 else it.coerceIn(30, 400) }
            j.optJSONObject("lights")?.let { prefs.lights = it }
            JSONObject().put("ok", true)
        }

        "/api/reset" -> {
            when (r.json().optString("what")) {
                "hue" -> { prefs.bridgeIp = null; prefs.appKey = null; prefs.clientKey = null; prefs.areaId = null; prefs.areaName = null }
                "tv" -> { prefs.tvUser = null; prefs.tvPass = null }
                "area" -> { prefs.areaId = null; prefs.areaName = null }
                "all" -> prefs.resetPairing()
            }
            JSONObject().put("ok", true)
        }

        else -> throw IllegalArgumentException("unknown ${r.path}")
    }

    private fun tvRequest(): JSONObject {
        var err: Throwable? = null
        for (h in listOfNotNull("127.0.0.1", localIp())) {
            val js = JointSpace(h)
            val p = runCatching { js.pairRequest() }.onFailure { err = it }.getOrNull() ?: continue
            tvPending = js to p
            return JSONObject().put("ok", true)
        }
        throw IllegalStateException("TV API not reachable: ${err?.message}")
    }

    private fun bindingTag(j: JSONObject): String {
        val tag=j.opt("bindingTag") as? String ?: throw IllegalArgumentException("invalid binding tag")
        require(tag.matches(Regex("[a-f0-9]{64}"))) { "invalid binding tag" }
        return tag
    }
    private fun state(): JSONObject {
        val profile = prefs.syncProfile()
        val version = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "?"
        return JSONObject()
            .put("ok", true)
            .put("version", version)
            .put("ready", prefs.ready)
            .put("huePaired", prefs.huePaired)
            .put("bridgeIp", prefs.bridgeIp)
            .put("tvPaired", prefs.tvPaired)
            .put("areaId", prefs.areaId)
            .put("areaName", prefs.areaName)
            .put("sofaType", prefs.sofaType)
            .put("mode", prefs.mode)
            .put("activeProfile",profile.id.wire).put("source",profile.source.wire)
            .put("smoothingMs",profile.smoothingMs)
            .put("brightness",profile.brightness.toDouble())
            .put("saturation",profile.saturation.toDouble())
            .put("tvWidthCm", prefs.tvWidthCm)
            .put("stripMode", prefs.stripMode)
            .put("hasGradient", SyncService.hasGradient ?: JSONObject.NULL)
            .put("tvWidthAuto", prefs.tvWidthAuto)
            .put("tvModel", TvInfo.model ?: JSONObject.NULL)
            .put("lights", prefs.lights)
            .put("knownLights", JSONArray(SyncService.knownLights.get()))
            .put("status", SyncService.status.get().name)
            .put("fps", SyncService.fps.get().toDouble())
            .put("restRate", SyncService.restRate.get().toDouble())
            .put("error", SyncService.lastError.get())
    }

    companion object {
        const val PORT = 8100

        fun localIp(): String? = runCatching {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback }
                .sortedBy { if (it.name.startsWith("eth") || it.name.startsWith("wlan")) 0 else 1 }
                .flatMap { it.inetAddresses.toList() }
                .firstOrNull { it is Inet4Address && !it.isLoopbackAddress }?.hostAddress
        }.getOrNull()

        fun address(ctx: Context): String? = localIp()?.let { "http://$it:$PORT" }

        /** What the QR code on the TV points to. */
        fun setupUrl(ctx: Context, prefs: Prefs): String? = address(ctx)?.let { "$it/?t=${prefs.webToken}" }
    }
}
