package nl.roeicoach.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import nl.roeicoach.core.TrailMode

/**
 * The settings of the app in one place (on Android SharedPreferences "settings", on iOS NSUserDefaults; see [KeyValueStore]). These are only the default values for new analyses and
 * views; everything stays adjustable per analysis or per screen. The camera settings (lens, 4K, stabilisation, auto-zoom) stay with Live.
 */
class AppSettings(
    private val store: KeyValueStore,
    /** Value of [useGpu] when the user never set it: off on Android, on on iOS (about twice as fast there, see docs/fase-9b-plan.md). A stored value always wins. */
    defaultUseGpu: Boolean = false,
) {

    /** Try the GPU for pose recognition (falling back to the CPU). Off by default. */
    var useGpu by mutableStateOf(store.getBoolean(GPU, defaultUseGpu))
        private set
    /** Default length of the rower in cm for new analyses; 0 = not set (the app then uses a default trunk size). */
    var heightCm by mutableIntStateOf(store.getInt(HEIGHT, 0))
        private set
    var trail by mutableStateOf(runCatching { TrailMode.valueOf(store.getString(TRAIL) ?: "") }.getOrDefault(TrailMode.Normal))
        private set

    /** Erg mode: sound signals (rower found, recording running, stopped, connection lost). On by default. */
    var ergSounds by mutableStateOf(store.getBoolean(ERG_SOUNDS, true))
        private set

    /** Erg mode: also offer the two demo ergometers (simulated PM5 and WaterRower) when choosing a device. Off by default, for everyone. */
    var showDemoErgs by mutableStateOf(store.getBoolean(ERG_DEMOS, false))
        private set

    /** Experimental: catch and finish on the blade ([nl.roeicoach.core.EventDefinition.BLADE]) instead of the hand extremes. Off by default. */
    var bladeEvents by mutableStateOf(store.getBoolean(BLADE, false))
        private set

    /** The definition of catch and finish for new analyses and the live stroke detection. */
    val eventDefinition: nl.roeicoach.core.EventDefinition get() = if (bladeEvents) nl.roeicoach.core.EventDefinition.BLADE else nl.roeicoach.core.EventDefinition.HAND_EXTREMA

    fun updateBladeEvents(v: Boolean) { bladeEvents = v; store.putBoolean(BLADE, v) }
    fun updateShowDemoErgs(v: Boolean) { showDemoErgs = v; store.putBoolean(ERG_DEMOS, v) }
    fun updateErgSounds(v: Boolean) { ergSounds = v; store.putBoolean(ERG_SOUNDS, v) }
    fun updateGpu(v: Boolean) { useGpu = v; store.putBoolean(GPU, v) }
    fun updateHeight(cm: Int) { heightCm = cm; store.putInt(HEIGHT, cm) }
    fun updateTrail(v: TrailMode) { trail = v; store.putString(TRAIL, v.name) }

    /** The default length for a new session (null if not set or nonsensical). */
    fun defaultHeightOrNull(): Int? = heightCm.takeIf { it in 100..230 }

    companion object {
        private const val BLADE = "bladeEvents"; private const val GPU = "gpu"; private const val HEIGHT = "height"; private const val TRAIL = "trail"; private const val ERG_SOUNDS = "ergSounds"; private const val ERG_DEMOS = "ergDemos";
        /** The single instance of this process (on Android with the Context, on iOS with [IosPlatformContext]). */
        fun get(context: PlatformContext): AppSettings = sharedAppSettings(context)
    }
}
