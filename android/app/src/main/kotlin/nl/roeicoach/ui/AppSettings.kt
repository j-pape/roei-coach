package nl.roeicoach.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import nl.roeicoach.core.TrailMode

/**
 * De instellingen van de app op een plek (SharedPreferences "settings"). Dit zijn alleen de standaardwaarden voor nieuwe analyses en
 * weergaven; per analyse of per scherm blijft alles aanpasbaar. De camera-instellingen (lens, 4K, stabilisatie, auto-zoom) blijven bij Live.
 */
class AppSettings private constructor(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** GPU voor de pose-herkenning proberen (met terugval op de CPU). Standaard uit. */
    var useGpu by mutableStateOf(prefs.getBoolean(GPU, false))
        private set
    /** Standaard lengte van de roeier in cm voor nieuwe analyses; 0 = niet ingesteld (dan rekent de app met een standaard rompmaat). */
    var heightCm by mutableIntStateOf(prefs.getInt(HEIGHT, 0))
        private set
    var trail by mutableStateOf(runCatching { TrailMode.valueOf(prefs.getString(TRAIL, null) ?: "") }.getOrDefault(TrailMode.Normal))
        private set

    /** Ergometer-stand: geluidssignalen (roeier gevonden, opname loopt, gestopt, verbinding weg). Standaard aan. */
    var ergSounds by mutableStateOf(prefs.getBoolean(ERG_SOUNDS, true))
        private set

    /** Experimenteel: inpik en uitpik op het blad ([nl.roeicoach.core.EventDefinition.BLADE]) in plaats van de handextrema. Standaard uit. */
    var bladeEvents by mutableStateOf(prefs.getBoolean(BLADE, false))
        private set

    /** De definitie van catch en finish voor nieuwe analyses en de live-haaldetectie. */
    val eventDefinition: nl.roeicoach.core.EventDefinition get() = if (bladeEvents) nl.roeicoach.core.EventDefinition.BLADE else nl.roeicoach.core.EventDefinition.HAND_EXTREMA

    fun updateBladeEvents(v: Boolean) { bladeEvents = v; prefs.edit().putBoolean(BLADE, v).apply() }
    fun updateErgSounds(v: Boolean) { ergSounds = v; prefs.edit().putBoolean(ERG_SOUNDS, v).apply() }
    fun updateGpu(v: Boolean) { useGpu = v; prefs.edit().putBoolean(GPU, v).apply() }
    fun updateHeight(cm: Int) { heightCm = cm; prefs.edit().putInt(HEIGHT, cm).apply() }
    fun updateTrail(v: TrailMode) { trail = v; prefs.edit().putString(TRAIL, v.name).apply() }

    /** De standaardlengte voor een nieuwe sessie (null als niet ingesteld of onzinnig). */
    fun defaultHeightOrNull(): Int? = heightCm.takeIf { it in 100..230 }

    companion object {
        private const val BLADE = "bladeEvents"; private const val GPU = "gpu"; private const val HEIGHT = "height"; private const val TRAIL = "trail"; private const val ERG_SOUNDS = "ergSounds";
        @Volatile private var instance: AppSettings? = null
        fun get(context: Context): AppSettings = instance ?: synchronized(this) { instance ?: AppSettings(context.applicationContext).also { instance = it } }
    }
}
