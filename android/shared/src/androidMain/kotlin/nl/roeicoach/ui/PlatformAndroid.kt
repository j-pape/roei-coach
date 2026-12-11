package nl.roeicoach.ui

import android.content.Context
import android.content.SharedPreferences

actual typealias PlatformContext = Context

/** The same SharedPreferences ("settings") and keys as before phase 9b-2, so existing user settings are preserved. */
class SharedPreferencesStore(private val prefs: SharedPreferences) : KeyValueStore {
    override fun getBoolean(key: String, default: Boolean) = prefs.getBoolean(key, default)
    override fun getInt(key: String, default: Int) = prefs.getInt(key, default)
    override fun getString(key: String): String? = prefs.getString(key, null)
    override fun putBoolean(key: String, value: Boolean) { prefs.edit().putBoolean(key, value).apply() }
    override fun putInt(key: String, value: Int) { prefs.edit().putInt(key, value).apply() }
    override fun putString(key: String, value: String) { prefs.edit().putString(key, value).apply() }
}

@Volatile private var instance: AppSettings? = null

internal actual fun sharedAppSettings(context: PlatformContext): AppSettings = instance ?: synchronized(SharedPreferencesStore::class.java) {
    instance ?: AppSettings(SharedPreferencesStore(context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE))).also { instance = it }
}
