package io.github.doc_clemens.ambihue
import android.content.Context
object R {object string {const val app_name=1};object drawable{const val ic_launcher=1}}
object Net {
 val sslFactory=javax.net.ssl.SSLContext.getDefault().socketFactory
 val anyHost=javax.net.ssl.HostnameVerifier { _,_-> true }
}
// Production WebConfig is separately validated by the emulator gate; this
// fixture compiles the worker, pairing, Hue HTTP/DTLS and colour pipeline.
class WebConfig(c:Context,p:Prefs){fun start(){};fun stop(){}}

// HomeKit network service deliberately not included in this sync-only gate.
class HomeKitControl(c:Context) {
 fun start(){started=true}
 fun stop(){started=false}
 fun changed(){}
 fun check(){}
 companion object {@Volatile var started=false}
}
