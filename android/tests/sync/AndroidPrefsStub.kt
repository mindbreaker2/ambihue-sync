package android.content

open class Context {
    companion object { const val MODE_PRIVATE = 0; const val WIFI_SERVICE="wifi"; const val NSD_SERVICE="nsd"; const val POWER_SERVICE="power" }
    private val delegate=MemoryStore()
    open fun getSharedPreferences(name:String,mode:Int):SharedPreferences=delegate.store
    val applicationContext get()=this
    fun getSystemService(name:String):Any=if(name==POWER_SERVICE)android.os.PowerManager() else error("Discovery is not allowed in integration fixture")
    fun <T> getSystemService(cls:Class<T>):T = cls.getDeclaredConstructor().newInstance()
    fun registerReceiver(receiver:BroadcastReceiver,filter:IntentFilter):Intent?=null
    fun unregisterReceiver(receiver:BroadcastReceiver){}
    fun startForegroundService(intent:Intent){}
    fun getString(id:Int)="AmbiHue test"
}
abstract class BroadcastReceiver { abstract fun onReceive(c:Context,i:Intent) }
class Intent { var action:String?=null; constructor(c:Context,cls:Class<*>);constructor();companion object { const val ACTION_SCREEN_OFF="screen_off";const val ACTION_SCREEN_ON="screen_on" } }
class IntentFilter {fun addAction(action:String){}}
interface SharedPreferences {
    fun getString(key: String, default: String?): String?
    fun getInt(key: String, default: Int): Int
    fun getFloat(key: String, default: Float): Float
    fun contains(key: String): Boolean
    fun edit(): Editor
    fun registerOnSharedPreferenceChangeListener(listener: OnSharedPreferenceChangeListener)
    fun unregisterOnSharedPreferenceChangeListener(listener: OnSharedPreferenceChangeListener)
    interface OnSharedPreferenceChangeListener { fun onSharedPreferenceChanged(p:SharedPreferences?,key:String?) }
    interface Editor {
        fun putString(key: String, value: String?): Editor
        fun putInt(key: String, value: Int): Editor
        fun putFloat(key: String, value: Float): Editor
        fun remove(key: String): Editor
        fun apply()
    }
}

class MemoryStore {
    private val values = java.util.concurrent.ConcurrentHashMap<String, Any>()
    private val callbacks = java.util.concurrent.CopyOnWriteArrayList<SharedPreferences.OnSharedPreferenceChangeListener>()
    val store: SharedPreferences = object : SharedPreferences {
        override fun getString(key: String, default: String?) = values[key] as? String ?: default
        override fun getInt(key: String, default: Int) = values[key] as? Int ?: default
        override fun getFloat(key: String, default: Float) = values[key] as? Float ?: default
        override fun contains(key: String) = values.containsKey(key)
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {callbacks.add(listener)}
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {callbacks.remove(listener)}
        override fun edit() = object : SharedPreferences.Editor {
            val updates = HashMap<String, Any?>()
            override fun putString(key: String, value: String?) = apply { updates[key] = value }
            override fun putInt(key: String, value: Int) = apply { updates[key] = value }
            override fun putFloat(key: String, value: Float) = apply { updates[key] = value }
            override fun remove(key: String) = apply { updates[key] = null }
            override fun apply() {
                val changed=updates.keys.filter{values[it]!=updates[it]}
                for ((k,v) in updates) if (v == null) values.remove(k) else values[k] = v
                changed.forEach{k->callbacks.forEach{it.onSharedPreferenceChanged(null,k)}}
            }
        }
    }

}
