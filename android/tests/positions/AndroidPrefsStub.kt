package android.content

abstract class Context {
    companion object { const val MODE_PRIVATE = 0 }
    abstract fun getSharedPreferences(name: String, mode: Int): SharedPreferences
}

interface SharedPreferences {
    fun getString(key: String, default: String?): String?
    fun getInt(key: String, default: Int): Int
    fun getFloat(key: String, default: Float): Float
    fun contains(key: String): Boolean
    fun edit(): Editor
    fun registerOnSharedPreferenceChangeListener(listener: OnSharedPreferenceChangeListener)
    fun unregisterOnSharedPreferenceChangeListener(listener: OnSharedPreferenceChangeListener)
    interface OnSharedPreferenceChangeListener
    interface Editor {
        fun putString(key: String, value: String?): Editor
        fun putInt(key: String, value: Int): Editor
        fun putFloat(key: String, value: Float): Editor
        fun remove(key: String): Editor
        fun apply()
    }
}

class MemoryContext : Context() {
    private val values = HashMap<String, Any>()
    private val store = object : SharedPreferences {
        override fun getString(key: String, default: String?) = values[key] as? String ?: default
        override fun getInt(key: String, default: Int) = values[key] as? Int ?: default
        override fun getFloat(key: String, default: Float) = values[key] as? Float ?: default
        override fun contains(key: String) = values.containsKey(key)
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {}
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {}
        override fun edit() = object : SharedPreferences.Editor {
            val updates = HashMap<String, Any?>()
            override fun putString(key: String, value: String?) = apply { updates[key] = value }
            override fun putInt(key: String, value: Int) = apply { updates[key] = value }
            override fun putFloat(key: String, value: Float) = apply { updates[key] = value }
            override fun remove(key: String) = apply { updates[key] = null }
            override fun apply() { for ((k,v) in updates) if (v == null) values.remove(k) else values[k] = v }
        }
    }
    override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = store
}
