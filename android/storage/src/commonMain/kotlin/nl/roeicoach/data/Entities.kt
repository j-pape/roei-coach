package nl.roeicoach.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * A saved analysis ("session"): a gallery analysis or a live recording. The full per-frame outcome lives in a file next to the database
 * (`rawFile`, see [RawStore]); this holds what is needed for the list, the overview and comparing with other sessions.
 * Version 2 of the schema (1 -> 2: `selectionJson`); changes go through a migration in [Migrations].
 */
@Entity(tableName = "sessions")
data class SessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Time of the analysis (ms since 1970). */
    val createdAt: Long,
    /** "gallery" or "live". */
    val source: String,
    val videoUri: String,
    val videoName: String,
    /** Name given by the coach (e.g. the rower); null = show the video name. */
    val name: String? = null,
    /** Height of the rower in cm (optional): for converting T (trunk length) to metres. */
    val riderHeightCm: Int? = null,
    val videoWidth: Int,
    val videoHeight: Int,
    val videoRotation: Int,
    val durationSec: Double,
    val fps: Double,
    /** Start frame of the tracking camera (normalised) and the time at which the analysis began. */
    val roiX: Double, val roiY: Double, val roiW: Double, val roiH: Double,
    val startSec: Double,
    /** Foot stretcher: "auto", "tap" (tapped by the coach) or "none". With the point in pixels of the displayed image. */
    val footMode: String,
    val footTapX: Double?, val footTapY: Double?,
    /** Analysis settings as JSON (method, mode, hull tracking, delegate, ...). */
    val settingsJson: String,
    val appVersion: String,
    /** Version of the calculation rules with which the summary and the metrics were computed ([SessionStore.ANALYSIS_VERSION]). */
    val analysisVersion: Int,
    /** File with the raw per-frame analysis, relative to the session folder of the app. */
    val rawFile: String,
    val thumbFile: String?,
    // summary (list)
    val strokeCount: Int,
    val reliableCount: Int,
    val meanSpm: Double?,
    val spmStd: Double?,
    val hasGps: Boolean,
    /** Median trunk length in image pixels (quality of the image). */
    val torsoPx: Double?,
    /** Mean metrics over the reliable strokes (id -> value), the spread and the mean O-diagram, as JSON; for comparing sessions. */
    val kpiMeanJson: String?,
    val kpiSpreadJson: String?,
    val odiagramJson: String?,
    /** Strokes chosen by the coach for the mean (JSON array of indices); null = automatic (the 5 most consistent). Since schema 2. */
    val selectionJson: String? = null,
    /** Boat type of a crew session ("1x", "2x", "4x", and since 0.5.1 "2-", "4-", "4+", "8+"); null = an ordinary session of a single rower. The session itself is then the stroke seat (seat 0). Since schema 3. */
    val boatType: String? = null,
    /** Viewing angle of the recording: "zijaanzicht" (side view, default) or "bovenaanzicht" (top view, drone, experimental). Since schema 5. */
    @ColumnInfo(defaultValue = "zijaanzicht") val viewMode: String = VIEW_SIDE,
    /**
     * Ergometer (schema 6, only for a recording in Ergometer mode; otherwise all null/0): kind of device (`ErgDeviceKind`, e.g. "PM5" or "DEMO_PM5"), name, firmware, the
     * synchronisation method ("EXACT" or "PER_STROKE"), the computed synchronisation as JSON (offset, drift, quality, clock data of the side track), the manual offset in ms
     * (stored separately: the player changes it), the raw log relative to the session folder (`erg-raw.jsonl.gz`) and the version of the erg analysis with which the rows in `erg_strokes` were computed.
     */
    val ergKind: String? = null,
    val ergName: String? = null,
    val ergFirmware: String? = null,
    val ergSyncMode: String? = null,
    val ergSyncJson: String? = null,
    @ColumnInfo(defaultValue = "0") val ergManualMs: Double = 0.0,
    val ergFile: String? = null,
    @ColumnInfo(defaultValue = "0") val ergAnalysisVersion: Int = 0,
    /**
     * State of the analysis (schema 7): [ANALYSIS_DONE] (default; also all sessions from before 0.8.0) or [ANALYSIS_PENDING] = a recording from Live or Ergometer mode that has not yet been analysed with the heavy model.
     * The result in the row and the raw file is then only the live result; the list and the session screen show "nog niet geanalyseerd" (not yet analysed) with an "Analyseer" (Analyse) button.
     */
    @ColumnInfo(defaultValue = "done") val analysisState: String = ANALYSIS_DONE,
) {
    /** Waiting for the analysis of the saved video (see [analysisState]). */
    val needsAnalysis: Boolean get() = analysisState == ANALYSIS_PENDING
}

const val ANALYSIS_DONE = "done"
const val ANALYSIS_PENDING = "pending"

/** Source of a session: an analysis of a video from the gallery, or a live recording. */
const val SOURCE_GALLERY = "gallery"
const val SOURCE_LIVE = "live"

const val VIEW_SIDE = "zijaanzicht"
const val VIEW_TOP = "bovenaanzicht"

@Entity(
    tableName = "strokes",
    foreignKeys = [ForeignKey(entity = SessionEntity::class, parentColumns = ["id"], childColumns = ["sessionId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("sessionId")],
)
data class StrokeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    /** Sequence number in the session (0-based). */
    val idx: Int,
    val catchSec: Double,
    val finishSec: Double,
    val nextCatchSec: Double,
    val spm: Double,
    val reliable: Boolean,
    /** Reasons for "uncertain" (codes of the stroke assessment), comma-separated. */
    val reasons: String,
    /** Boat source of the stroke: "hull", "tap" or "hipMean". */
    val boatSource: String?,
    /** Sequence verdict in the drive and the recovery ("ok", "early", "unknown") and the certainty ("firm", "tentative", "none"). */
    val driveOrder: String?,
    val recoveryOrder: String?,
    val orderStatement: String?,
    /** Sequence timing in ms (peak and start times, deviations) as JSON. */
    val sequenceJson: String?,
    /** Segment profile (legs, back, arms) on 101 points from catch to next catch, as JSON `{"legs":[..],"trunk":[..],"arms":[..]}` (null = missing). */
    val profileJson: String?,
    /** Metrics of the stroke (id -> value) as JSON; null if the stroke has no valid handle path. */
    val kpiJson: String?,
    val kneeCatchDeg: Double?,
    val kneeFinishDeg: Double?,
    val trunkCatchDeg: Double?,
    val trunkFinishDeg: Double?,
    /** Slide length (hip displacement in the drive) in T. */
    val slideT: Double?,
    val gpsSpeedMps: Double?,
    val gpsSplitSec: Double?,
)

/**
 * Seat in a crew session (schema 3). Seat 0 is the stroke seat and shares the raw file of the session (`rawFile` empty); the other seats each have their own
 * `raw.json.gz` in the session folder. `direction`, `vetoed` and `missing` are the outcomes of the crew tracking that the calculation core needs on reopening.
 */
@Entity(
    tableName = "seats",
    foreignKeys = [ForeignKey(entity = SessionEntity::class, parentColumns = ["id"], childColumns = ["sessionId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("sessionId")],
)
data class SeatEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    /** 0 = stroke seat, then toward the bow. */
    val seat: Int,
    val label: String,
    val rawFile: String,
    val direction: Int,
    val vetoed: Int,
    val missing: Int,
    val detectedFraction: Double,
    /** Side of the oar (sweep rowing, schema 4): "port", "starboard" or "none" (sculling). */
    @androidx.room.ColumnInfo(defaultValue = "none") val oarSide: String = "none",
)

/**
 * One stroke of the ergometer (schema 6). Everything the device did not supply is null. `videoStartSec` = start of the stroke in video time (PM5: start of the force curve; FTMS: estimated catch),
 * without the manual offset; `videoStrokeIdx` = the linked stroke from the video analysis (index in `strokes.idx`). The force curve is stored as compact JSON in `curveJson`.
 */
@Entity(
    tableName = "erg_strokes",
    foreignKeys = [ForeignKey(entity = SessionEntity::class, parentColumns = ["id"], childColumns = ["sessionId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("sessionId")],
)
data class ErgStrokeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val idx: Int,
    val strokeCount: Int?,
    val phoneNanos: Long,
    val pmTimeSec: Double?,
    val driveTimeSec: Double?,
    val recoveryTimeSec: Double?,
    val driveLengthM: Double?,
    val strokeDistanceM: Double?,
    val peakForceN: Double?,
    val avgForceN: Double?,
    val workJ: Double?,
    val powerW: Int?,
    val splitSec500: Double?,
    val spm: Double?,
    val heartRate: Int?,
    val dragFactor: Int?,
    /** Anomalies (`ErgAnomaly`), comma-separated. */
    val anomalies: String,
    val videoStartSec: Double?,
    val videoStrokeIdx: Int?,
    val curveJson: String?,
)

/** Default values of [SessionEntity] for tests and migrations. */
object SessionEntityDefaults { const val viewMode = VIEW_SIDE }
