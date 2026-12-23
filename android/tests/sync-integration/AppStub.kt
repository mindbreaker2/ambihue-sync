package android.app
import android.content.Context
import android.content.Intent
import android.os.IBinder
open class Service:Context() {
 open fun onBind(intent:Intent?):IBinder?=null
 open fun onCreate(){}
 open fun onStartCommand(intent:Intent?,flags:Int,startId:Int)=0
 open fun onDestroy(){}
 fun startForeground(id:Int,n:Notification){}
 fun startForeground(id:Int,n:Notification,type:Int){}
 companion object { const val START_STICKY=1 }
}
class Notification { class Builder(c:Context,channel:String) {
 fun setContentTitle(s:String)=this
 fun setSmallIcon(i:Int)=this
 fun build()=Notification()
} }
class NotificationChannel(id:String,label:String,importance:Int)
class NotificationManager {fun createNotificationChannel(c:NotificationChannel){}; companion object {const val IMPORTANCE_MIN=1}}
