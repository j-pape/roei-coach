package nl.roeicoach.erg

import nl.roeicoach.core.erg.ErgDeviceKind
import nl.roeicoach.core.erg.ErgStroke
import nl.roeicoach.core.erg.ErgSyncMode
import nl.roeicoach.core.erg.SyncQuality

/**
 * A stroke of the ergometer with its place in the video: `videoStartSec` = start of the stroke in video time with the found offset and drift (so for the PM5 the start of the curve aligned to
 * the video catch) but without the manual offset; `videoIndex` = linked video stroke (index in the session strokes).
 */
class ErgStrokeRow(val stroke: ErgStroke, val videoStartSec: Double?, val videoIndex: Int?)

/** The computed synchronisation (without the manual offset, which is stored separately per session). Fields that do not exist for the method are null. */
class ErgSyncInfo(
    val mode: ErgSyncMode,
    val quality: SyncQuality,
    /** Extra offset (s) on top of the clock mapping, at `refVideoSec`; and the drift (ppm) after it. */
    val offsetSec: Double,
    val driftPpm: Double,
    val refVideoSec: Double,
    val matched: Int,
    val spreadMs: Double?,
    /** PER_STROKE: stated precision (s), stroke offset, "chosen on the clock only" and tempo deviation (%). */
    val precisionSec: Double?,
    val shift: Int?,
    val priorOnly: Boolean,
    val rateMismatchPct: Double?,
    /** Uncertainty of the clock mapping camera -> phone (ms) and the source ("REALTIME" or "UNKNOWN"); null without clock data. */
    val clockUncertaintyMs: Double?,
    val clockSource: String?,
)

/** Everything of the ergometer for a reopened session ([nl.roeicoach.analysis.AnalysisResult.withErg]). */
class ErgSessionData(
    val sessionId: Long,
    val kind: ErgDeviceKind,
    val deviceName: String,
    val firmware: String?,
    val sync: ErgSyncInfo,
    val rows: List<ErgStrokeRow>,
    /** Manual offset in ms: plus = the ergometer data comes later in the video. */
    val manualOffsetMs: Double,
    /** Combined analysis with the video (step E): findings, mean curve; computed on opening from the rows and the video analysis (null as long as not computed). */
    val combined: nl.roeicoach.core.erg.ErgCombinedResult? = null,
) {
    fun withCombined(c: nl.roeicoach.core.erg.ErgCombinedResult?) = ErgSessionData(sessionId, kind, deviceName, firmware, sync, rows, manualOffsetMs, c)
    val isDemo: Boolean get() = kind == ErgDeviceKind.DEMO_PM5 || kind == ErgDeviceKind.DEMO_WATERROWER
    val hasCurves: Boolean get() = rows.any { it.stroke.forceCurve != null }
}
