package android.os
interface IBinder
class PowerManager { val isInteractive=true }
object Build {object VERSION{const val SDK_INT=34}}
object SystemClock {fun elapsedRealtime()=System.nanoTime()/1_000_000L}
