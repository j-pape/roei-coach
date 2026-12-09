package nl.roeicoach.ui

/**
 * Het platformobject waarmee instellingen worden opgehaald: op Android de `Context` (typealias), op iOS een leeg object ([IosPlatformContext]).
 * Zo blijft `AppSettings.get(context)` op alle plekken in :app gelijk.
 */
expect abstract class PlatformContext

/** Eenvoudige sleutel-waardeopslag voor de instellingen: SharedPreferences op Android, NSUserDefaults op iOS. */
interface KeyValueStore {
    fun getBoolean(key: String, default: Boolean): Boolean
    fun getInt(key: String, default: Int): Int
    fun getString(key: String): String?
    fun putBoolean(key: String, value: Boolean)
    fun putInt(key: String, value: Int)
    fun putString(key: String, value: String)
}

/** De gedeelde [AppSettings] van dit platform (één exemplaar per proces). */
internal expect fun sharedAppSettings(context: PlatformContext): AppSettings
