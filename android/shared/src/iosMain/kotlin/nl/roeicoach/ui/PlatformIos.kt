package nl.roeicoach.ui

import platform.Foundation.NSUserDefaults

actual abstract class PlatformContext

/** iOS heeft geen context nodig: dit object geeft de aanroeper aan `AppSettings.get`. */
object IosPlatformContext : PlatformContext()

/** NSUserDefaults met dezelfde sleutels als Android. `objectForKey` is nodig om "niet ingesteld" te herkennen (boolForKey geeft dan false, ook als de standaard true is). */
class UserDefaultsStore(private val defaults: NSUserDefaults = NSUserDefaults.standardUserDefaults) : KeyValueStore {
    override fun getBoolean(key: String, default: Boolean) = if (defaults.objectForKey(key) == null) default else defaults.boolForKey(key)
    override fun getInt(key: String, default: Int) = if (defaults.objectForKey(key) == null) default else defaults.integerForKey(key).toInt()
    override fun getString(key: String): String? = defaults.stringForKey(key)
    override fun putBoolean(key: String, value: Boolean) = defaults.setBool(value, forKey = key)
    override fun putInt(key: String, value: Int) = defaults.setInteger(value.toLong(), forKey = key)
    override fun putString(key: String, value: String) = defaults.setObject(value, forKey = key)
}

private val instance: AppSettings by lazy { AppSettings(UserDefaultsStore()) }

internal actual fun sharedAppSettings(context: PlatformContext): AppSettings = instance
