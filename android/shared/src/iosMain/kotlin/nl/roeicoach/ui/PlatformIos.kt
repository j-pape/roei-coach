package nl.roeicoach.ui

import platform.Foundation.NSUserDefaults

actual abstract class PlatformContext

/** iOS needs no context: this object is what the caller passes to `AppSettings.get`. */
object IosPlatformContext : PlatformContext()

/** NSUserDefaults with the same keys as Android. `objectForKey` is needed to recognise "not set" (boolForKey then gives false, even if the default is true). */
class UserDefaultsStore(private val defaults: NSUserDefaults = NSUserDefaults.standardUserDefaults) : KeyValueStore {
    override fun getBoolean(key: String, default: Boolean) = if (defaults.objectForKey(key) == null) default else defaults.boolForKey(key)
    override fun getInt(key: String, default: Int) = if (defaults.objectForKey(key) == null) default else defaults.integerForKey(key).toInt()
    override fun getString(key: String): String? = defaults.stringForKey(key)
    override fun putBoolean(key: String, value: Boolean) = defaults.setBool(value, forKey = key)
    override fun putInt(key: String, value: Int) = defaults.setInteger(value.toLong(), forKey = key)
    override fun putString(key: String, value: String) = defaults.setObject(value, forKey = key)
}

private val instance: AppSettings by lazy { AppSettings(UserDefaultsStore(), defaultUseGpu = true) }

internal actual fun sharedAppSettings(context: PlatformContext): AppSettings = instance
