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
 * Android-schil om de opslag in :storage (fase 9b-5): de sessiemap en de zijspoormap komen uit `Context`, de app-versie uit BuildConfig, en de oude aanroepen met `File` en `Bitmap`
 * blijven werken. De bestanden staan op dezelfde plek en onder dezelfde namen als voorheen (`filesDir/sessions`, `getExternalFilesDir/sidecars`, `roei-coach.db`).
 */

/** De sessie-opslag van de app (database + bestanden). Standaard: `AppDatabase.get(context)`, `filesDir/sessions` en `getExternalFilesDir/sidecars`; de parameters zijn voor tests. */
fun SessionStore(
    context: Context,
    db: AppDatabase = AppDatabase.get(context),
    root: File = File(context.filesDir, "sessions"),
    /** Map met de zijsporen en erg-logs van de live-opnames (`<naam>.roei.json`, `<naam>.erg-raw.jsonl.gz`); die gaan bij het verwijderen van een live-sessie mee. */
    sidecarDir: File? = context.getExternalFilesDir(null)?.let { File(it, "sidecars") },
): SessionStore = FileSessionStore(
    db, root.toOkioPath(), sidecarDir?.toOkioPath(), FileSystem.SYSTEM, BuildConfig.VERSION_NAME,
    onWarning = { msg, t -> Log.w("RoeiCoach", msg, t) },
)

/** JPEG (kwaliteit 80) van een miniatuur: dezelfde codering als voorheen in `SessionStore.save`. */
fun Bitmap.toJpeg(): ByteArray = ByteArrayOutputStream().also { compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()

/** Zoals [SessionStore.save], met de miniatuur als `Bitmap`. */
suspend fun SessionStore.save(
    result: AnalysisResult, videoUri: String, source: String, settings: SessionSettings, thumb: Bitmap?, name: String? = null, riderHeightCm: Int? = null,
    crewRaw: CrewRaw? = null, boatType: String? = null, oar: List<OarSide> = emptyList(), analysisState: String = ANALYSIS_DONE,
): Long = save(result, videoUri, source, settings, withContext(Dispatchers.IO) { thumb?.toJpeg() }, name, riderHeightCm, crewRaw, boatType, oar, analysisState)

/** Zoals [SessionStore.attachErg], met het erg-log als `File`. */
suspend fun SessionStore.attachErg(id: Long, log: File, clock: SidecarClock?, kind: ErgDeviceKind, deviceName: String, firmware: String?) =
    attachErg(id, log.toOkioPath(), clock, kind, deviceName, firmware)

/** De sessiemap-bestanden als `File` (voor Android-API's die een `File` willen). */
fun SessionStore.fileOfAsFile(e: SessionEntity): File = fileOf(e).toFile()
fun SessionStore.thumbFileOf(e: SessionEntity): File? = thumbOf(e)?.toFile()
fun SessionStore.ergFileOfAsFile(e: SessionEntity): File? = ergFileOf(e)?.toFile()

/**
 * Bewaart een drone-analyse (bovenaanzicht, experimenteel) als sessie: de per-frame-metingen in `drone.json.gz` ([DroneStore]), de samenvatting
 * (halen, SPM) in de rij en `viewMode = bovenaanzicht`. Bij "onzeker" blijft de samenvatting leeg (geen halen, geen SPM): er worden geen cijfers getoond.
 * De drone-opslag blijft in `:app` (geen drone in de eerste iOS-versie).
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

/** Heropent een drone-sessie uit `drone.json.gz` (geen videodecodering). Null als het geen drone-sessie is. */
suspend fun SessionStore.openDrone(id: Long): Pair<SessionEntity, DroneOutcome>? = withContext(Dispatchers.Default) {
    val e = session(id) ?: return@withContext null
    if (e.viewMode != VIEW_TOP) return@withContext null
    e to DroneStore.read(fileOf(e).toFile())
}
