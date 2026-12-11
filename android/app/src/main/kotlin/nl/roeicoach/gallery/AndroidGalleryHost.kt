package nl.roeicoach.gallery

import android.app.Application
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.SystemClock
import android.provider.OpenableColumns
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import com.google.mediapipe.tasks.vision.core.RunningMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import nl.roeicoach.analysis.AnalysisInfo
import nl.roeicoach.analysis.AnalysisResult
import nl.roeicoach.analysis.CrewAnalyzer
import nl.roeicoach.analysis.CrewRaw
import nl.roeicoach.analysis.CrewResult
import nl.roeicoach.analysis.DebugExport
import nl.roeicoach.analysis.PoseModel
import nl.roeicoach.analysis.PoseRunner
import nl.roeicoach.analysis.PoseUse
import nl.roeicoach.analysis.VideoAnalyzer
import nl.roeicoach.core.AnalysisMode
import nl.roeicoach.core.AnalysisParams
import nl.roeicoach.core.OarSide
import nl.roeicoach.core.Pose
import nl.roeicoach.core.Pt
import nl.roeicoach.core.Roi
import nl.roeicoach.core.torsoMeasure
import nl.roeicoach.data.SessionRecorder
import nl.roeicoach.data.SessionStore
import nl.roeicoach.data.saveDrone
import nl.roeicoach.data.toJpeg
import nl.roeicoach.drone.DroneOutcome
import nl.roeicoach.drone.DroneReportPdf
import nl.roeicoach.drone.DroneRunner
import nl.roeicoach.export.ExportOptions
import nl.roeicoach.export.VideoExporter
import nl.roeicoach.live.SidecarReader
import nl.roeicoach.live.readGpsOnly
import nl.roeicoach.sessions.ReportPdf
import nl.roeicoach.sessions.Texts
import nl.roeicoach.sessions.sharePdf
import nl.roeicoach.ui.AppSettings
import nl.roeicoach.ui.appVersion
import nl.roeicoach.ui.logInfo
import nl.roeicoach.ui.logWarn
import nl.roeicoach.video.AutoPick
import nl.roeicoach.video.VideoDecoder
import nl.roeicoach.video.VideoInfo
import java.io.File

/** ExoPlayer achter de gedeelde [VideoPlayer]-interface. */
class ExoVideoPlayer(val exo: ExoPlayer) : VideoPlayer {
    override val positionMs: Long get() = exo.currentPosition
    override val isPlaying: Boolean get() = exo.isPlaying
    override var playWhenReady: Boolean
        get() = exo.playWhenReady
        set(v) { exo.playWhenReady = v }
    override val speed: Float get() = exo.playbackParameters.speed
    override fun setSpeed(speed: Float) = exo.setPlaybackSpeed(speed)
    override var repeatAll: Boolean
        get() = exo.repeatMode == Player.REPEAT_MODE_ALL
        set(v) { exo.repeatMode = if (v) Player.REPEAT_MODE_ALL else Player.REPEAT_MODE_OFF }
    override val isEnded: Boolean get() = exo.playbackState == Player.STATE_ENDED
    private var seekDone: (() -> Unit)? = null
    private val seekListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) { if (playbackState == Player.STATE_READY) finishSeek() }
    }
    private val handler = Handler(exo.applicationLooper)
    private val seekTimeout = Runnable { finishSeek() }

    init { exo.addListener(seekListener) }

    /** Calls the callback of the running seek (once). A seek that is superseded by a newer one is finished too. */
    private fun finishSeek() {
        handler.removeCallbacks(seekTimeout)
        val d = seekDone ?: return
        seekDone = null
        d()
    }

    /** Scrubbing: nearest sync frame (fast); release and programmatic seeks: exact. Done = playback ready again, or after 150 ms at the latest (a seek inside the buffer may not leave READY). */
    override fun seekToMs(ms: Long, exact: Boolean, onDone: () -> Unit) {
        finishSeek()
        exo.setSeekParameters(if (exact) SeekParameters.EXACT else SeekParameters.CLOSEST_SYNC)
        seekDone = onDone
        exo.seekTo(ms)
        handler.postDelayed(seekTimeout, 150)
    }
    override fun play() = exo.play()
    override fun pause() = exo.pause()
    override fun release() { handler.removeCallbacks(seekTimeout); exo.removeListener(seekListener); exo.release() }
}

/** De Android-invulling van [GalleryHost]: de bestaande code (ExoPlayer, MediaPipe, MediaCodec, MediaStore, FileProvider) onveranderd. */
class AndroidGalleryHost(private val app: Application) : GalleryHost {
    override val isDebuggable: Boolean = AnalysisInfo.isDebuggable(app)
    override fun analysisInfo(result: AnalysisResult): String = AnalysisInfo.text(app, result)
    override val canAnalyse: Boolean = true
    override val supportsDrone: Boolean = true
    override val canExport: Boolean = true

    override fun createPlayer(uri: String, durationSec: Double, muted: Boolean): VideoPlayer {
        // de emulator-decoder (goldfish) faalt op 1080p-bufferinvoer; zet die achteraan zodat de software-decoder wordt gebruikt (geen effect op echte toestellen)
        val selector = MediaCodecSelector { mime, secure, tunneling ->
            MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling).sortedBy { it.name.contains("goldfish") }
        }
        val factory = DefaultRenderersFactory(app).setMediaCodecSelector(selector).setEnableDecoderFallback(true)
        val exo = ExoPlayer.Builder(app, factory).build().apply { setMediaItem(MediaItem.fromUri(Uri.parse(uri))); prepare() }
        if (muted) exo.volume = 0f
        return ExoVideoPlayer(exo)
    }

    override suspend fun probe(uri: String): VideoInfo = VideoDecoder(app, Uri.parse(uri)).probe()

    /** Voorbeeldbeeld (alleen voor het aanwijzen; de analyse knipt zelf op volle resolutie uit de gedecodeerde frames). */
    override suspend fun previewFrame(uri: String, timeSec: Double): ImageBitmap {
        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(app, Uri.parse(uri))
            // getScaledFrameAtTime geeft het beeld al gedraaid (zoals getoond); 2000 px zodat een kleine roeier nog te zien is
            return (mmr.getScaledFrameAtTime((timeSec * 1e6).toLong(), MediaMetadataRetriever.OPTION_CLOSEST, 2000, 2000) ?: error("Geen beeld")).asImageBitmap()
        } finally {
            mmr.release()
        }
    }

    /** Zoek personen op het volledige voorbeeldbeeld en laat [AutoPick] beslissen of de app zelf mag kiezen. */
    override suspend fun autoDecide(preview: ImageBitmap, info: VideoInfo): AutoPick.Decision = try {
        PoseRunner(app, PoseModel.forUse(PoseUse.FindPersons), mode = RunningMode.IMAGE, numPoses = 5).use { pose ->
            val cands = pose.detect(preview.asAndroidBitmap(), 0).mapNotNull { p ->
                val m = torsoMeasure(p, 0.4, info.width.toDouble(), info.height.toDouble()) ?: return@mapNotNull null
                AutoPick.Candidate(m.x, m.y, m.torsoPx / info.height)
            }
            AutoPick.decide(cands)
        }
    } catch (e: Exception) {
        logWarn(TAG, "automatische roeierkeuze mislukt", e)
        AutoPick.Decision.NeedsTap(AutoPick.NeedsTapReason.NoPerson)
    }

    override suspend fun findPoses(preview: ImageBitmap, max: Int): List<Pose> =
        PoseRunner(app, PoseModel.forUse(PoseUse.FindPersons), mode = RunningMode.IMAGE, numPoses = max).use { it.detect(preview.asAndroidBitmap(), 0) }

    override suspend fun analyseRider(req: RiderRequest, onProgress: (done: Int, total: Int) -> Unit): AnalysisResult {
        val uri = Uri.parse(req.uri)
        val raw = VideoAnalyzer.extract(app, uri, req.roi, req.startSec, preferGpu = req.preferGpu, footTap = req.footTap, hullTracking = req.hullTracking, autoFoot = req.autoFoot, hullStride = req.hullStride, onProgress = onProgress)
        val r0 = AnalysisResult.compute(displayName(uri), raw, req.params, req.mode)
        return withSidecarGps(r0, uri)
    }

    override suspend fun analyseCrew(
        uri: String, seeds: List<Roi>, startSec: Double, preferGpu: Boolean, params: AnalysisParams, mode: AnalysisMode, oar: List<OarSide>, heightCm: Int?,
        onProgress: (done: Int, total: Int) -> Unit,
    ): Pair<CrewRaw, CrewResult> {
        val u = Uri.parse(uri)
        val raw = CrewAnalyzer.extract(app, u, seeds, startSec, preferGpu = preferGpu) { d, t -> onProgress(d, t) }
        return raw to CrewResult.compute(displayName(u), raw, params, mode, oar, heightCm)
    }

    override suspend fun analyseDrone(uri: String, info: VideoInfo, startSec: Double, tap: Pt, onProgress: (done: Int, total: Int) -> Unit): DroneHandle {
        val u = Uri.parse(uri)
        val outcome = DroneRunner.run(app, u, info, displayName(u), startSec, tap, "1x", onProgress)
        val r = outcome.result
        logInfo(TAG, "DRONE_ANALYSIS_DONE ms=${outcome.elapsedMs} frames=${r.times.size} fps=${r.fps} precheck=${r.precheck.level} spm=${r.spm} pxPerM=${"%.1f".format(java.util.Locale.US, r.rig.sigma)} reasons=${r.precheck.reasons}")
        logDroneSummary(outcome)
        return outcome
    }

    /** Samenvatting van de drone-analyse in de logcat (voor de vergelijking met het lab: `DRONE_SUMMARY ...`). */
    private fun logDroneSummary(o: DroneOutcome) {
        val r = o.result
        val f = { x: Double? -> if (x == null) "-" else "%.2f".format(java.util.Locale.US, x) }
        val s = r.seats.firstOrNull()
        logInfo(TAG, "DRONE_SUMMARY spm=${f(r.spm)} spmAuto=${f(r.spmAuto)} catch=${f(s?.catchDeg?.mean)} finish=${f(s?.finishDeg?.mean)} arc=${f(s?.arcDeg?.mean)} strokes=${s?.strokes} " +
            "sym=${f(r.symmetry.firstOrNull()?.rms)}/${f(r.symmetry.firstOrNull()?.meanDiff)} headingSd=${f(r.heading?.sdDeg)} precheck=${r.precheck.level} px/m=${f(r.rig.sigma)}")
    }

    override suspend fun debugExport(result: AnalysisResult, exportName: String, elapsedMs: Long) {
        val f = File(app.getExternalFilesDir(null), "export/$exportName.json")
        DebugExport.write(result, f, elapsedMs, app)
    }

    override suspend fun debugCrew(uri: String, seeds: List<Roi>, startSec: Double, name: String, offline: Boolean, oar: List<OarSide>) {
        CrewDebug.run(app, Uri.parse(uri), seeds, startSec, name, offline, oar)
    }

    override suspend fun thumbnail(uri: String, startSec: Double): ByteArray? {
        val u = Uri.parse(uri)
        try { app.contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { /* niet elke bron kent persistente rechten */ }
        return withContext(Dispatchers.IO) { SessionRecorder.thumbnail(app, u, startSec)?.toJpeg() }
    }

    override suspend fun saveDrone(store: SessionStore, handle: DroneHandle, uri: String, startSec: Double): Long {
        val u = Uri.parse(uri)
        try { app.contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
        val thumb: Bitmap? = withContext(Dispatchers.IO) { SessionRecorder.thumbnail(app, u, startSec) }
        return store.saveDrone(handle as DroneOutcome, uri, thumb)
    }

    override suspend fun shareCrewReport(store: SessionStore, sessionId: Long, boatType: String, crew: CrewResult, highlight: Int?, references: List<nl.roeicoach.analysis.CrewReference>) {
        val file = withContext(Dispatchers.Default) {
            val o = store.open(sessionId) ?: error("sessie niet gevonden")
            val d = o.derived
            val texts = Texts(d.torsoMeters, d.torsoFromHeight, appVersion(app))
            val dir = File(app.cacheDir, "shared").apply { mkdirs() }
            val f = File(dir, "ploeg-$boatType-rapport.pdf")
            ReportPdf.write(f, o, null, null, emptyList(), texts, crew, highlight, references)
            if (app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) f.copyTo(File(app.getExternalFilesDir(null), "ploeg-$boatType-rapport.pdf"), true)
            f
        }
        logInfo(TAG, "CREW_REPORT_DONE ${file.length()}")
        sharePdf(app, file, "Rapport delen")
    }

    override suspend fun shareDroneReport(handle: DroneHandle) {
        val outcome = handle as DroneOutcome
        val file = withContext(Dispatchers.Default) {
            val dir = File(app.cacheDir, "shared").apply { mkdirs() }
            val base = outcome.fileName.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9_-]"), "_")
            val f = File(dir, "$base-drone-rapport.pdf")
            DroneReportPdf.write(f, outcome)
            if (app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) f.copyTo(File(app.getExternalFilesDir(null), "$base-drone-rapport.pdf"), true)
            f
        }
        logInfo(TAG, "DRONE_REPORT_DONE ${file.length()}")
        sharePdf(app, file, "Rapport delen")
    }

    override suspend fun exportVideo(uri: String, result: AnalysisResult, opts: ExportOptions, onProgress: (done: Int, total: Int) -> Unit): ExportedVideo {
        val dir = File(app.cacheDir, "shared")
        val base = result.fileName.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9_-]"), "_")
        val file = File(dir, "$base-analyse.mp4")
        try {
            VideoExporter.export(app, Uri.parse(uri), result, file, opts, onProgress)
        } catch (e: kotlinx.coroutines.CancellationException) {
            file.delete()
            throw e
        }
        logInfo(TAG, "EXPORT_VIDEO_FILE ${file.absolutePath}")
        if (app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) file.copyTo(File(app.getExternalFilesDir(null), file.name), true)
        return ExportedVideo(file.path, file.length())
    }

    /** Heeft de opname een zijspoor van de live-stand (`sidecars/<naam>.roei.json`), dan komt de GPS daaruit (de analyse zelf wordt altijd opnieuw berekend, zie README). */
    private fun withSidecarGps(r: AnalysisResult, uri: Uri): AnalysisResult {
        return try {
            val base = displayName(uri).substringBeforeLast('.')
            val f = File(File(app.getExternalFilesDir(null), "sidecars"), "$base.roei.json")
            if (!f.exists()) return r
            val gps = SidecarReader.readGpsOnly(f).gps
            if (gps.isEmpty()) r else r.withGps(gps)
        } catch (e: Exception) {
            logWarn(TAG, "zijspoor lezen mislukt", e)
            r
        }
    }

    private fun displayName(uri: Uri): String {
        if (uri.scheme == "file") return File(uri.path ?: "").name
        return try {
            app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            } ?: "video"
        } catch (_: Exception) {
            "video"
        }
    }

    companion object { const val TAG = "RoeiCoach" }
}

/** De galerij-ViewModel voor Android, zoals voorheen met alleen de `Application`. */
fun GalleryViewModel(app: Application): GalleryViewModel = GalleryViewModel(SessionStore(app), AndroidGalleryHost(app), AppSettings.get(app))
