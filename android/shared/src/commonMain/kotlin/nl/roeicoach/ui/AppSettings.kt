package nl.roeicoach.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import nl.roeicoach.core.TrailMode

/**
 * De instellingen van de app op een plek (op Android SharedPreferences "settings", op iOS NSUserDefaults; zie [KeyValueStore]). Dit zijn alleen de standaardwaarden voor nieuwe analyses en
 * weergaven; per analyse of per scherm blijft alles aanpasbaar. De camera-instellingen (lens, 4K, stabilisatie, auto-zoom) blijven bij Live.
 */
class AppSettings(private val store: KeyValueStore) {

    /** GPU voor de pose-herkenning proberen (met terugval op de CPU). Standaard uit. */
    var useGpu by mutableStateOf(store.getBoolean(GPU, false))
        private set
    /** Standaard lengte van de roeier in cm voor nieuwe analyses; 0 = niet ingesteld (dan rekent de app met een standaard rompmaat). */
    var heightCm by mutableIntStateOf(store.getInt(HEIGHT, 0))
        private set
    var trail by mutableStateOf(runCatching { TrailMode.valueOf(store.getString(TRAIL) ?: "") }.getOrDefault(TrailMode.Normal))
        private set

    /** Ergometer-stand: geluidssignalen (roeier gevonden, opname loopt, gestopt, verbinding weg). Standaard aan. */
    var ergSounds by mutableStateOf(store.getBoolean(ERG_SOUNDS, true))
        private set

    /** Experimenteel: inpik en uitpik op het blad ([nl.roeicoach.core.EventDefinition.BLADE]) in plaats van de handextrema. Standaard uit. */
    var bladeEvents by mutableStateOf(store.getBoolean(BLADE, false))
        private set

    /** De definitie van catch en finish voor nieuwe analyses en de live-haaldetectie. */
    val eventDefinition: nl.roeicoach.core.EventDefinition get() = if (bladeEvents) nl.roeicoach.core.EventDefinition.BLADE else nl.roeicoach.core.EventDefinition.HAND_EXTREMA

    fun updateBladeEvents(v: Boolean) { bladeEvents = v; store.putBoolean(BLADE, v) }
    fun updateErgSounds(v: Boolean) { ergSounds = v; store.putBoolean(ERG_SOUNDS, v) }
    fun updateGpu(v: Boolean) { useGpu = v; store.putBoolean(GPU, v) }
    fun updateHeight(cm: Int) { heightCm = cm; store.putInt(HEIGHT, cm) }
    fun updateTrail(v: TrailMode) { trail = v; store.putString(TRAIL, v.name) }

    /** De standaardlengte voor een nieuwe sessie (null als niet ingesteld of onzinnig). */
    fun defaultHeightOrNull(): Int? = heightCm.takeIf { it in 100..230 }

    companion object {
        private const val BLADE = "bladeEvents"; private const val GPU = "gpu"; private const val HEIGHT = "height"; private const val TRAIL = "trail"; private const val ERG_SOUNDS = "ergSounds";
        /** Het ene exemplaar van dit proces (op Android met de Context, op iOS met [IosPlatformContext]). */
        fun get(context: PlatformContext): AppSettings = sharedAppSettings(context)
    }
}
