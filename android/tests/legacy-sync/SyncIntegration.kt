package io.github.doc_clemens.ambihue

import org.bouncycastle.tls.*
import org.bouncycastle.tls.crypto.impl.bc.BcTlsCrypto
import org.json.JSONObject
import java.net.*
import java.io.*
import java.security.SecureRandom
import java.security.cert.Certificate
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLHandshakeException
import kotlin.concurrent.thread

/** All HTTPS is intercepted in-process; the only real networking is DTLS to
 * a mock server explicitly bound to 127.0.0.1:2100. No user/physical devices. */
private const val AREA="11111111-2222-3333-4444-555555555555"
private const val APP="fixture-app"
private const val CLIENT="00112233445566778899aabbccddeeff"
private const val OWNER="fixture-owner"
private fun clip(data:String)="""{"errors":[],"data":$data}"""
private data class Http(val code:Int,val body:String,val headers:Map<String,String> = emptyMap())
private object Bridge {
 @Volatile var state="inactive"
 @Volatile var owner:String?=null
 @Volatile var style:String?=null
 @Volatile var processed=128
 @Volatile var measured=128
 @Volatile var tvFailure=false
 @Volatile var tlsFailure=false
 @Volatile var rejectStart=false
 val requests=CopyOnWriteArrayList<String>()
 val packets=CopyOnWriteArrayList<ByteArray>()
 val packetTimes=CopyOnWriteArrayList<Long>()
 fun reset() {state="inactive";owner=null;style=null;processed=128;measured=128;tvFailure=false;tlsFailure=false;rejectStart=false;requests.clear();packets.clear();packetTimes.clear()}
 private fun layer(v:Int)="""{"layer1":{"left":{"0":{"r":$v,"g":0,"b":0}},"right":{"0":{"r":$v,"g":0,"b":0}},"top":{"0":{"r":$v,"g":0,"b":0}},"bottom":{"0":{"r":$v,"g":0,"b":0}}}}"""
 private fun area()="""{"id":"$AREA","metadata":{"name":"Fixture area"},"status":"$state","active_streamer":${owner?.let { """{"rid":"$it","rtype":"auth_v1"}""" } ?: "null"},"channels":[{"channel_id":1,"position":{"x":-1,"y":0,"z":0},"members":[{"service":{"rtype":"entertainment","rid":"service-lamp"},"index":0}]}]}"""
 @Synchronized fun dispatch(method:String,url:URL,body:String,headers:Map<String,String>):Http {
   check(url.host=="127.0.0.1") {"fixture blocked non-loopback request"}
   val path=url.path;requests.add("$method $path")
   if(path.startsWith("/6/")){
     if(tlsFailure)throw SSLHandshakeException("fixture TLS failure")
     if(path=="/6/pair/request")return Http(200,"""{"auth_key":"fixture-tv-key","timestamp":12345}""")
     if(path=="/6/pair/grant")return Http(200,"{}")
     // Force actual JointSpace Digest retry for a newly constructed client.
     if(headers.keys.none{it.equals("Authorization",true)})return Http(401,"{}",mapOf("WWW-Authenticate" to "Digest realm=\"fixture\", nonce=\"nonce\", qop=\"auth\""))
     return when(path){
       "/6/menuitems/settings/structure"->Http(404,"{}")
       "/6/ambilight/currentconfiguration"->style?.let { Http(200,"""{"styleName":"$it"}""") } ?: Http(404,"")
       "/6/ambilight/topology"->Http(200,"""{"left":1,"right":1,"top":1,"bottom":1}""")
       "/6/ambilight/processed"->if(tvFailure)Http(500,"{}") else Http(200,layer(processed))
       "/6/ambilight/measured"->if(tvFailure)Http(500,"{}") else Http(200,layer(measured))
       else->Http(404,"{}")
     }
   }
   if(path=="/api" && method=="POST")return Http(200,"""[{"success":{"username":"$APP","clientkey":"$CLIENT"}}]""")
   if(path=="/auth/v1")return Http(200,"{}",mapOf("hue-application-id" to OWNER))
   check(headers.entries.any{it.key.equals("hue-application-key",true)&&it.value==APP}) {"Hue mock authentication missing"}
   if(path=="/clip/v2/resource/entertainment_configuration/$AREA"&&method=="PUT") {
     when(JSONObject(body).getString("action")){
       "start"->{
         requests.add("ACTION start")
         if(rejectStart)return Http(200,"""{"errors":[{"description":"fixture rejection"}],"data":[]}""")
         check(state=="inactive") {"fixture attempted to claim occupied area"}
         state="active";owner=OWNER
       }
       "stop"->{requests.add("ACTION stop");check(state=="active"&&owner==OWNER);state="inactive";owner=null}
       else->error("unexpected action")
     }
     return Http(200,clip("""[{"rid":"$AREA","rtype":"entertainment_configuration"}]"""))
   }
   return when(path) {
     "/clip/v2/resource/entertainment_configuration", "/clip/v2/resource/entertainment_configuration/$AREA"->Http(200,clip("[${area()}]"))
     "/clip/v2/resource/entertainment"->Http(200,clip("""[{"id":"service-lamp","owner":{"rid":"device-lamp","rtype":"device"}}]"""))
     "/clip/v2/resource/scene"->Http(200,clip("[]"))
     "/clip/v2/resource/device"->Http(200,clip("""[{"id":"device-lamp","metadata":{"name":"Fixture Play"},"product_data":{"model_id":"LCT024","product_name":"Hue Play"}}]"""))
     "/clip/v2/resource/light"->Http(200,clip("""[{"id":"light-lamp","owner":{"rid":"device-lamp","rtype":"device"},"on":{"on":true},"dimming":{"brightness":35},"color":{"xy":{"x":0.3,"y":0.3}}}]"""))
     "/clip/v2/resource/light/light-lamp"->{requests.add("ACTION restore");Http(200,clip("""[{"rid":"light-lamp","rtype":"light"}]"""))}
     else->Http(404,"{}")
   }
 }
}
private class FakeConnection(url:URL):HttpsURLConnection(url) {
 private val output=ByteArrayOutputStream()
 private val headers=HashMap<String,String>()
 private val result:Http by lazy {Bridge.dispatch(requestMethod,url,output.toString("UTF-8"),headers)}
 override fun connect(){}
 override fun disconnect(){}
 override fun usingProxy()=false
 override fun getCipherSuite()="fixture HTTPS"
 override fun getLocalCertificates():Array<Certificate>?=null
 override fun getServerCertificates():Array<Certificate> = emptyArray()
 override fun setRequestProperty(key:String,value:String){headers[key]=value}
 override fun getOutputStream():OutputStream=output
 override fun getResponseCode()=result.code
 override fun getHeaderField(name:String):String?=result.headers.entries.firstOrNull{it.key.equals(name,true)}?.value
 override fun getInputStream():InputStream=ByteArrayInputStream(result.body.toByteArray())
 override fun getErrorStream():InputStream=ByteArrayInputStream(result.body.toByteArray())
}
private class LocalDtls:Closeable {
 private val sock=DatagramSocket(null).apply { reuseAddress=false;bind(InetSocketAddress("127.0.0.1",2100));soTimeout=6000 }
 private val closed=AtomicBoolean(false)
 @Volatile var failure:Throwable?=null
 private val worker=thread(isDaemon=true,name="fixture-dtls") {
   try {
     val first=DatagramPacket(ByteArray(1600),1600);sock.receive(first);sock.connect(first.socketAddress)
     val transport=object:DatagramTransport {
       var pending:ByteArray?=first.data.copyOf(first.length)
       override fun getReceiveLimit()=1400
       override fun getSendLimit()=1400
       override fun receive(buf:ByteArray,off:Int,len:Int,waitMillis:Int):Int{
         pending?.let{pending=null;it.copyInto(buf,off);return it.size}
         return try {sock.soTimeout=waitMillis.coerceAtLeast(1);val packet=DatagramPacket(buf,off,len);sock.receive(packet);packet.length} catch(e:SocketTimeoutException){-1}
       }
       override fun send(buf:ByteArray,off:Int,len:Int){sock.send(DatagramPacket(buf,off,len))}
       override fun close(){sock.close()}
     }
     val identity=object:TlsPSKIdentityManager{
       override fun getHint():ByteArray?=null
       override fun getPSK(id:ByteArray):ByteArray?=if(String(id)==APP)CLIENT.chunked(2).map{it.toInt(16).toByte()}.toByteArray() else null
     }
     val server=object:PSKTlsServer(BcTlsCrypto(SecureRandom()),identity){
       override fun getSupportedVersions()=ProtocolVersion.DTLSv12.only()
       override fun getSupportedCipherSuites()=intArrayOf(CipherSuite.TLS_PSK_WITH_AES_128_GCM_SHA256)
     }
     val dtls=DTLSServerProtocol().accept(server,transport)
     val bytes=ByteArray(1400)
     while(!closed.get()){
       val n=dtls.receive(bytes,0,bytes.size,500)
       if(n>0){Bridge.packets.add(bytes.copyOf(n));Bridge.packetTimes.add(System.nanoTime())}
     }
   }catch(e:Throwable){if(!closed.get())failure=e}
 }
 override fun close(){closed.set(true);sock.close();worker.join(1000)}
}
private fun waitFor(label:String,timeout:Long=8000,condition:()->Boolean){
 val until=System.nanoTime()+timeout*1_000_000
 while(System.nanoTime()<until){if(condition())return;Thread.sleep(25)}
 error("Timeout $label, status=${SyncService.status.get()}, error=${SyncService.lastError.get()}, actions=${Bridge.requests.filter{it.startsWith("ACTION")}}")
}
private fun pair(service:SyncService):Prefs {
 val prefs=Prefs(service)
 check(!prefs.ready)
 val hue=Hue("127.0.0.1")
 val credentials=hue.tryPair()?:error("mock Hue pairing failed")
 prefs.bridgeIp="127.0.0.1";prefs.appKey=credentials.first;prefs.clientKey=credentials.second
 val tv=JointSpace("127.0.0.1");val pending=tv.pairRequest()
 check(tv.pairGrant(pending,"1234"))
 prefs.tvHost=tv.host;prefs.tvUser=tv.user;prefs.tvPass=tv.pass;prefs.areaId=AREA
 prefs.smoothingMs=0
 check(Prefs(service).ready);check(Prefs(service).mode=="ambilight");check(Prefs(service).brightness==1f);check(Prefs(service).stripMode=="fast")
 return prefs
}
private fun isBlack(packet:ByteArray):Boolean {
 val offset=16+AREA.length
 check(packet.copyOfRange(0,9).decodeToString()=="HueStream")
 check(packet.size==offset+7 && packet[offset].toInt()==1)
 return packet.copyOfRange(offset+1,offset+7).all{it.toInt()==0}
}
private fun start(service:SyncService){service.onCreate()}
private fun stop(service:SyncService){
 service.onDestroy()
 // Test uses actual service worker; wait for its cleanup before next case.
 val field=SyncService::class.java.getDeclaredField("worker");field.isAccessible=true
 (field.get(service) as? Thread)?.let{it.join(4000);check(!it.isAlive){"fixture worker failed to stop"}}
 val hk=SyncService::class.java.getDeclaredField("homekitExecutor");hk.isAccessible=true
 (hk.get(service) as java.util.concurrent.ExecutorService).awaitTermination(2,java.util.concurrent.TimeUnit.SECONDS)
}
private fun rgb(packet:ByteArray):List<Int> {
 isBlack(packet) // also validates exact HueStream v2 header/channel/length
 val off=16+AREA.length+1
 return (0..2).map { ((packet[off+it*2].toInt() and 255) shl 8) or (packet[off+it*2+1].toInt() and 255) }
}
private fun metric(label:String){
 val samples=Bridge.packets.map(::rgb)
 val colored=samples.filter{it.any{v->v>0}}
 val times=Bridge.packetTimes.toList()
 val rate=if(times.size>1)(times.size-1)*1e9/(times.last()-times.first()) else 0.0
 println("METRIC $label packets=${samples.size} nonblack=${colored.size} black=${samples.size-colored.size} sampledRgb16=${colored.lastOrNull()} receiveHz=%.1f appReportedSendHz=%.1f".format(java.util.Locale.US,rate,SyncService.fps.get()))
}
fun main(){
 val golden=System.getenv("LEGACY_TEST_MODE")!="compat"
 URL.setURLStreamHandlerFactory{protocol->if(protocol=="https")object:URLStreamHandler(){override fun openConnection(url:URL)=FakeConnection(url)} else null}
 Bridge.reset()
 LocalDtls().use { dtls->
   val service=SyncService();val prefs=pair(service);prefs.mode="ambilight"
   start(service)
   try{
     waitFor("legacy unknown state with nonblack processed starts actual DTLS"){Bridge.packets.any{!isBlack(it)}}
     check(Bridge.requests.count{it=="ACTION start"}==1);check(dtls.failure==null)
     check(Bridge.packets.map(::rgb).any{it[0]>0 && it[1]==0 && it[2]==0})
     waitFor("legacy sender rate after 5s",8000){SyncService.fps.get()>0f}
     check(SyncService.fps.get() in 10f..40f)
     metric("unknown-activation")
     println("PASS historical pairing, unknown activation, CLIP claim, real DTLS PSK and nonblack processed HueStream RGB")
     // Record historical weakness: unknown activation is inferred from nonblack
     // processed output on every poll; a genuinely dark scene can stop sync.
     if(golden){
       Bridge.processed=0;Bridge.measured=0
       waitFor("historical black unknown stops area"){Bridge.requests.contains("ACTION stop")}
       waitFor("historical restore"){Bridge.requests.contains("ACTION restore")}
       println("OBSERVED historical weakness: both layers black + unknown activation stops stream")
     }else{
       prefs.setSyncEnabled(false)
       waitFor("manual off after unknown activation"){Bridge.requests.contains("ACTION stop")}
     }
   }finally{stop(service)}
 }
 Bridge.reset();Bridge.style="FOLLOW_VIDEO";Bridge.processed=0;Bridge.measured=165
 LocalDtls().use {
   val service=SyncService();pair(service)
   start(service)
   try{
     waitFor("historical processed-zero measured fallback"){Bridge.packets.any{!isBlack(it)}}
     check(Bridge.requests.contains("GET /6/ambilight/processed")&&Bridge.requests.contains("GET /6/ambilight/measured"))
     metric("processed-zero-measured")
     println("PASS historical all-zero processed fallback gives actual nonblack measured HueStream packet")
     val before=Bridge.packets.size;Bridge.measured=0
     waitFor("explicit-on real black"){Bridge.packets.drop(before).any(::isBlack)}
     Thread.sleep(1700);check(Bridge.state=="active")
     Bridge.style="OFF"
     waitFor("explicit off stops and restores"){Bridge.requests.contains("ACTION restore")}
     println("PASS explicit ON keeps black output streaming; explicit OFF stops and restores")
   }finally{stop(service)}
 }
 Bridge.reset();Bridge.style="OFF"
 val off=SyncService();pair(off);start(off)
 try{waitFor("explicit OFF waiting"){SyncService.status.get()==SyncService.Status.WAITING};Thread.sleep(150);check(Bridge.requests.none{it=="ACTION start"});println("PASS explicit OFF in With Ambilight mode never claims bridge")}finally{stop(off)}
 Bridge.reset();Bridge.style="OFF"
 LocalDtls().use {
   val service=SyncService();val prefs=pair(service);prefs.mode="always"
   start(service)
   var stopped=false
   try{
     waitFor("explicit Always overrides TV state"){Bridge.packets.any{!isBlack(it)}}
     prefs.setSyncEnabled(false)
     waitFor("legacy mode toggle stops"){Bridge.requests.contains("ACTION stop")}
     // Real restore occurs when stop cleanup succeeds; legacy interrupt can
     // bypass restoration, record this as observed instead of requiring a new guarantee.
     Thread.sleep(500)
     println("OBSERVED toggle restore=${Bridge.requests.contains("ACTION restore")}")
     check(prefs.mode=="off")
     stop(service);stopped=true
     prefs.setSyncEnabled(true);check(Prefs(service).mode=="always")
     println("PASS historical Always and mode toggle; saved active mode survives preference instance change")
   }finally{if(!stopped)stop(service)}
 }
 if(golden){
 Bridge.reset();Bridge.style="FOLLOW_VIDEO"
 LocalDtls().use {
   val service=SyncService();val prefs=pair(service);start(service)
   try{
     waitFor("pre-error nonblack stream"){Bridge.packets.any{!isBlack(it)}}
     val before=Bridge.packets.size;Bridge.tvFailure=true
     waitFor("historical invalid source emitted black"){Bridge.packets.drop(before).any(::isBlack)}
     Thread.sleep(2200)
     check(Bridge.state=="active" && SyncService.status.get()==SyncService.Status.SYNCING)
     println("OBSERVED historical weakness: source HTTP failure can send black and keep stale session active, no freshness watchdog")
     prefs.setSyncEnabled(false);waitFor("manual off after error"){Bridge.requests.contains("ACTION stop")}
   }finally{stop(service)}
 }
 Bridge.reset();Bridge.style=""
 check(JointSpace("127.0.0.1","fixture","fixture").ambilightOn()==true)
 println("OBSERVED historical weakness: blank styleName interpreted as ON (not unknown)")
 }
 Bridge.reset();val unpaired=SyncService();start(unpaired)
 try{Thread.sleep(400);check(!Prefs(unpaired).ready);check(Bridge.requests.none{it=="ACTION start"});println("PASS unpaired install does not claim bridge")}finally{stop(unpaired)}
 println(if(golden)"LEGACY GOLDEN SYNC PASS (actual 0.8.3 production worker and HTTP clients, real loopback DTLS; Android/HomeKit/WebConfig stubbed)" else "LEGACY POSITIVE COMPATIBILITY SCENARIOS PASS")
}
