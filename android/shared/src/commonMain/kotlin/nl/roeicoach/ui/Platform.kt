package nl.roeicoach.ui

/**
 * The platform object used to retrieve settings: on Android the `Context` (typealias), on iOS an empty object ([IosPlatformContext]).
 * This keeps `AppSettings.get(context)` the same in all places in :app.
 */
expect abstract class PlatformContext

/** Simple key-value storage for the settings: SharedPreferences on Android, NSUserDefaults on iOS. */
interface KeyValueStore {
    fun getBoolean(key: String, default: Boolean): Boolean
    fun getInt(key: String, default: Int): Int
    fun getString(key: String): String?
    fun putBoolean(key: String, value: Boolean)
    fun putInt(key: String, value: Int)
    fun putString(key: String, value: String)
}

/** The shared [AppSettings] of this platform (one instance per process). */
internal expect fun sharedAppSettings(context: PlatformContext): AppSettings
