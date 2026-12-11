package nl.roeicoach.data

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import nl.roeicoach.BuildConfig
import nl.roeicoach.analysis.AnalysisResult
import nl.roeicoach.analysis.CrewRaw
import nl.roeicoach.core.OarSide
import nl.roeicoach.core.drone.PrecheckLevel
import nl.roeicoach.core.erg.ErgDeviceKind
import nl.roeicoach.drone.DroneOutcome
import nl.roeicoach.drone.DroneStore
import nl.roeicoach.json.JsonArr
import nl.roeicoach.json.JsonObj
import nl.roeicoach.live.SidecarClock
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import java.io.ByteArrayOutputStream
import java.io.File

/*
 * Android shell around the storage in :storage (phase 9b-5): the session folder and the sidecar folder come from `Context`, the app version from BuildConfig, and the old calls with `File` and `Bitmap`
 * keep working. The files are in the same place and under the same names as before (`filesDir/sessions`, `getExternalFilesDir/sidecars`, `roei-coach.db`).
 */

/** The app's session storage (database + files). Default: `AppDatabase.get(context)`, `filesDir/sessions` and `getExternalFilesDir/sidecars`; the parameters are for tests. */
fun SessionStore(
    context: Context,
    db: AppDatabase = AppDatabase.get(context),
    root: File = File(context.filesDir, "sessions"),
    /** Folder with the sidecars and erg logs of the live recordings (`<name>.roei.json`, `<name>.erg-raw.jsonl.gz`); these are deleted together with a live session. */
    sidecarDir: File? = context.getExternalFilesDir(null)?.let { File(it, "sidecars") },
): SessionStore = FileSessionStore(
    db, root.toOkioPath(), sidecarDir?.toOkioPath(), FileSystem.SYSTEM, BuildConfig.VERSION_NAME,
    onWarning = { msg, t -> Log.w("RoeiCoach", msg, t) },
)

/** JPEG (quality 80) of a thumbnail: the same encoding as before in `SessionStore.save`. */
fun Bitmap.toJpeg(): ByteArray = ByteArrayOutputStream().also { compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()

/** Like [SessionStore.save], with the thumbnail as a `Bitmap`. */
suspend fun SessionStore.save(
    result: AnalysisResult, videoUri: String, source: String, settings: SessionSettings, thumb: Bitmap?, name: String? = null, riderHeightCm: Int? = null,
    crewRaw: CrewRaw? = null, boatType: String? = null, oar: List<OarSide> = emptyList(), analysisState: String = ANALYSIS_DONE,
): Long = save(result, videoUri, source, settings, withContext(Dispatchers.IO) { thumb?.toJpeg() }, name, riderHeightCm, crewRaw, boatType, oar, analysisState)

/** Like [SessionStore.attachErg], with the erg log as a `File`. */
suspend fun SessionStore.attachErg(id: Long, log: File, clock: SidecarClock?, kind: ErgDeviceKind, deviceName: String, firmware: String?) =
    attachErg(id, log.toOkioPath(), clock, kind, deviceName, firmware)

/** The session folder files as `File` (for Android APIs that want a `File`). */
fun SessionStore.fileOfAsFile(e: SessionEntity): File = fileOf(e).toFile()
fun SessionStore.thumbFileOf(e: SessionEntity): File? = thumbOf(e)?.toFile()
fun SessionStore.ergFileOfAsFile(e: SessionEntity): File? = ergFileOf(e)?.toFile()

/**
 * Saves a drone analysis (top view, experimental) as a session: the per-frame measurements in `drone.json.gz` ([DroneStore]), the summary
 * (strokes, SPM) in the row and `viewMode = bovenaanzicht`. For "uncertain" the summary stays empty (no strokes, no SPM): no numbers are shown.
 * The drone storage stays in `:app` (no drone in the first iOS version).
 */
suspend fun SessionStore.saveDrone(o: DroneOutcome, videoUri: String, thumb: Bitmap? = null): Long = withContext(Dispatchers.IO) {
    val sub = newFolderName()
    val rawRel = "$sub/${DroneStore.FILE}"
    DroneStore.write((root / rawRel).toFile(), o)
    var thumbRel: String? = null
    if (thumb != null) {
        thumbRel = "$sub/thumb.jpg"
        val f = (root / thumbRel).toFile()
        f.parentFile?.mkdirs()
        f.outputStream().use { thumb.compress(Bitmap.CompressFormat.JPEG, 80, it) }
    }
    val res = o.result
    val ok = res.precheck.level == PrecheckLevel.OK
    val strokes = res.seats.firstOrNull()?.strokes ?: 0
    val settings = JsonObj().put("view", VIEW_TOP).put("preset", o.preset).put("precheck", res.precheck.level.name.lowercase()).put("reasons", JsonArr(res.precheck.reasons)).toString()
    val e = SessionEntity(
        createdAt = System.currentTimeMillis(), source = SessionRecorder.SOURCE_GALLERY, videoUri = videoUri, videoName = o.fileName,
        videoWidth = o.video.width, videoHeight = o.video.height, videoRotation = o.video.rotation, durationSec = o.video.durationSec, fps = res.fps,
        roiX = (o.tapU - 0.05).coerceIn(0.0, 0.9), roiY = (o.tapV - 0.05).coerceIn(0.0, 0.9), roiW = 0.1, roiH = 0.1, startSec = o.startSec, footMode = "none", footTapX = null, footTapY = null,
        settingsJson = settings, appVersion = BuildConfig.VERSION_NAME, analysisVersion = SessionAnalytics.VERSION, rawFile = rawRel, thumbFile = thumbRel,
        strokeCount = if (ok) strokes else 0, reliableCount = if (ok) strokes else 0, meanSpm = if (ok) res.spm else null, spmStd = null, hasGps = false, torsoPx = null,
        kpiMeanJson = null, kpiSpreadJson = null, odiagramJson = null, boatType = null, viewMode = VIEW_TOP,
    )
    insert(e)
}

/** Reopens a drone session from `drone.json.gz` (no video decoding). Null if it is not a drone session. */
suspend fun SessionStore.openDrone(id: Long): Pair<SessionEntity, DroneOutcome>? = withContext(Dispatchers.Default) {
    val e = session(id) ?: return@withContext null
    if (e.viewMode != VIEW_TOP) return@withContext null
    e to DroneStore.read(fileOf(e).toFile())
}
