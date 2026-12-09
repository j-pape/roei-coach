package nl.roeicoach.erg

import nl.roeicoach.core.erg.ErgDeviceKind
import nl.roeicoach.core.erg.ErgStroke
import nl.roeicoach.core.erg.ErgSyncMode
import nl.roeicoach.core.erg.SyncQuality

/**
 * Een haal van de ergometer met zijn plek in de video: `videoStartSec` = begin van de haal in videotijd met de gevonden verschuiving en drift (dus bij PM5 het begin van de curve uitgelijnd op
 * de video-inpik) maar zonder de handmatige schuif; `videoIndex` = gekoppelde video-haal (index in de sessiehalen).
 */
class ErgStrokeRow(val stroke: ErgStroke, val videoStartSec: Double?, val videoIndex: Int?)

/** De berekende synchronisatie (zonder de handmatige schuif, die staat per sessie apart). Velden die bij de methode niet bestaan zijn null. */
class ErgSyncInfo(
    val mode: ErgSyncMode,
    val quality: SyncQuality,
    /** Extra verschuiving (s) bovenop de klokmapping, op `refVideoSec`; en de drift (ppm) erna. */
    val offsetSec: Double,
    val driftPpm: Double,
    val refVideoSec: Double,
    val matched: Int,
    val spreadMs: Double?,
    /** PER_STROKE: gestelde precisie (s), haalverschuiving, "alleen op de klok gekozen" en tempo-afwijking (%). */
    val precisionSec: Double?,
    val shift: Int?,
    val priorOnly: Boolean,
    val rateMismatchPct: Double?,
    /** Onzekerheid van de klokmapping camera -> telefoon (ms) en de bron ("REALTIME" of "UNKNOWN"); null zonder klokgegevens. */
    val clockUncertaintyMs: Double?,
    val clockSource: String?,
)

/** Alles van de ergometer bij een heropende sessie ([nl.roeicoach.analysis.AnalysisResult.withErg]). */
class ErgSessionData(
    val sessionId: Long,
    val kind: ErgDeviceKind,
    val deviceName: String,
    val firmware: String?,
    val sync: ErgSyncInfo,
    val rows: List<ErgStrokeRow>,
    /** Handmatige schuif in ms: plus = de ergometerdata komt later in de video. */
    val manualOffsetMs: Double,
    /** Gecombineerde analyse met de video (stap E): bevindingen, gemiddelde curve; bij het openen berekend uit de rijen en de videoanalyse (null zolang niet berekend). */
    val combined: nl.roeicoach.core.erg.ErgCombinedResult? = null,
) {
    fun withCombined(c: nl.roeicoach.core.erg.ErgCombinedResult?) = ErgSessionData(sessionId, kind, deviceName, firmware, sync, rows, manualOffsetMs, c)
    val isDemo: Boolean get() = kind == ErgDeviceKind.DEMO_PM5 || kind == ErgDeviceKind.DEMO_WATERROWER
    val hasCurves: Boolean get() = rows.any { it.stroke.forceCurve != null }
}
