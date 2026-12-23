package android.util
object Log {fun w(tag:String,msg:String)=0;fun w(tag:String,msg:String,e:Throwable)=0;fun i(tag:String,msg:String)=0}
object Base64 { const val DEFAULT=0;const val NO_WRAP=2;fun decode(s:String,flags:Int)=java.util.Base64.getDecoder().decode(s);fun encodeToString(s:ByteArray,flags:Int)=java.util.Base64.getEncoder().encodeToString(s) }
