package nl.roeicoach.gallery

import android.app.Application
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.SystemClock
import android.provider.OpenableColumns
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.lifecycle.viewModelScope
import com.google.mediapipe.tasks.vision.core.RunningMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nl.roeicoach.R
import nl.roeicoach.analysis.AnalysisResult
import nl.roeicoach.analysis.DebugExport
import nl.roeicoach.analysis.PoseRunner
import nl.roeicoach.analysis.VideoAnalyzer
import nl.roeicoach.core.AnalysisParams
import nl.roeicoach.core.Roi
import nl.roeicoach.core.StrokeMethod
import nl.roeicoach.core.torsoMeasure
import nl.roeicoach.core.Pt
import nl.roeicoach.video.AutoPick
import nl.roeicoach.video.RoiSelection
import nl.roeicoach.video.VideoDecoder
import nl.roeicoach.video.VideoInfo
import java.io.File

/** Stand van de MP4-export (leeft in de ViewModel, dus ook na draaien van het scherm). */
sealed interface ExportState {
    data object Idle : ExportState
    class Running(val done: Int, val total: Int, val startMs: Long) : ExportState
    class Done(val file: File, val elapsedMs: Long, val shared: Boolean = false) : ExportState
    class Failed(val detail: String?) : ExportState
}

sealed interface GalleryState {
    data object Idle : GalleryState

    /** Eerste beeld getoond; de coach tikt op de roeier. `roi` = het startkader (automatisch gekozen of door een tik). */
    class Selecting(
        val uri: Uri,
        val preview: Bitmap,
        val video: VideoInfo,
        /** Tijd van het getoonde beeld; de analyse begint hier (het kader hoort bij dit beeld). */
        val timeSec: Double,
        val roi: Roi?,
        val roiIsAuto: Boolean,
        val autoBusy: Boolean,
        /** De app durft niet te kiezen (meerdere personen, te klein, niets gevonden): een tik is verplicht. */
        val needsTap: AutoPick.NeedsTapReason?,
        /** Optioneel getikt bootpunt (voetenbord of boeg van deze roeier), genormaliseerd in het getoonde beeld; null = overgeslagen. */
        val footTap: Pt? = null,
        /** Een tik wijst nu het voetenbord aan in plaats van de roeier. */
        val footMode: Boolean = false,
    ) : GalleryState

    class Analysing(val uri: Uri, val done: Int, val total: Int, val startMs: Long = 0L) : GalleryState

    class Done(val uri: Uri, val result: AnalysisResult) : GalleryState

    /** `messageRes` is een tekst uit strings.xml; `detail` de technische reden. */
    class Failed(val messageRes: Int, val detail: String?) : GalleryState
}

class GalleryViewModel(app: Application) : AndroidViewModel(app) {
    private val _state = MutableStateFlow<GalleryState>(GalleryState.Idle)
    val state: StateFlow<GalleryState> = _state.asStateFlow()
    private var job: Job? = null
    private var exportJob: Job? = null
    private val _export = MutableStateFlow<ExportState>(ExportState.Idle)
    val exportState: StateFlow<ExportState> = _export.asStateFlow()

    private var player: ExoPlayer? = null
    private var playerUri: Uri? = null
    private var insetPlayer: ExoPlayer? = null

    /** De player leeft hier, zodat hij het draaien van het scherm overleeft (positie en spelen/pauze blijven behouden). */
    fun playerFor(uri: Uri): ExoPlayer {
        player?.let { if (playerUri == uri) return it }
        releasePlayer()
        val p = newPlayer(uri)
        player = p
        playerUri = uri
        return p
    }

    /** Tweede player (zonder geluid) voor de volgcamera-inset; het afspeelscherm houdt hem gelijk met de hoofdplayer. */
    fun insetPlayerFor(uri: Uri): ExoPlayer {
        insetPlayer?.let { if (playerUri == uri) return it }
        insetPlayer?.release()
        return newPlayer(uri).also { it.volume = 0f; insetPlayer = it }
    }

    private fun newPlayer(uri: Uri): ExoPlayer {
        // de emulator-decoder (goldfish) faalt op 1080p-bufferinvoer; zet die achteraan zodat de software-decoder wordt gebruikt (geen effect op echte toestellen)
        val selector = MediaCodecSelector { mime, secure, tunneling ->
            MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling).sortedBy { it.name.contains("goldfish") }
        }
        val factory = DefaultRenderersFactory(getApplication<Application>()).setMediaCodecSelector(selector).setEnableDecoderFallback(true)
        return ExoPlayer.Builder(getApplication<Application>(), factory).build().apply { setMediaItem(MediaItem.fromUri(uri)); prepare() }
    }

    private fun releasePlayer() {
        insetPlayer?.release()
        insetPlayer = null
        player?.release()
        player = null
        playerUri = null
    }

    /** Exporteert de analysevideo naar een MP4 in de cache (`export/VideoExporter.kt`); voortgang en annuleren via [exportState] en [cancelExport]. */
    fun startExport(opts: nl.roeicoach.export.ExportOptions) {
        val d = _state.value as? GalleryState.Done ?: return
        if (_export.value is ExportState.Running) return
        val dir = File(getApplication<Application>().cacheDir, "shared")
        val base = d.result.fileName.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9_-]"), "_")
        val file = File(dir, "$base-analyse.mp4")
        val startMs = SystemClock.elapsedRealtime()
        _export.value = ExportState.Running(0, d.result.frames.size, startMs)
        exportJob = viewModelScope.launch {
            try {
                withContext(Dispatchers.Default) {
                    nl.roeicoach.export.VideoExporter.export(getApplication(), d.uri, d.result, file, opts) { done, total ->
                        if (done % 5 == 0 || done == total) _export.value = ExportState.Running(done, total, startMs)
                    }
                }
                val ms = SystemClock.elapsedRealtime() - startMs
                Log.i(TAG, "EXPORT_VIDEO_DONE ${file.absolutePath} bytes=${file.length()} ms=$ms")
                _export.value = ExportState.Done(file, ms)
            } catch (e: CancellationException) {
                file.delete()
                _export.value = ExportState.Idle
                throw e
            } catch (e: Throwable) {
                Log.e(TAG, "export mislukt", e)
                _export.value = ExportState.Failed(e.message)
            }
        }
    }

    fun cancelExport() { exportJob?.cancel(); _export.value = ExportState.Idle }
    fun dismissExport() { if (_export.value !is ExportState.Running) _export.value = ExportState.Idle }
    fun markShared() { (_export.value as? ExportState.Done)?.let { _export.value = ExportState.Done(it.file, it.elapsedMs, true) } }

    override fun onCleared() = releasePlayer()

    /** Staat de galerij-stand open (blijft bij draaien van het scherm behouden). */
    var galleryOpen by mutableStateOf(false)

    /** Parameters van de analyse; in debug te wisselen (hand/cycle) voor de vergelijking met het lab. */
    private var params: AnalysisParams = VideoAnalyzer.PARAMS

    /** Pose-delegate: GPU proberen (met automatische terugval op CPU). Standaard CPU: de GPU-delegate rekent in float16 en kan de landmarks iets veranderen. */
    var useGpu by mutableStateOf(false)
    /** Standaard LIVE (causaal): de offline-modus (heupgemiddelde met naar binnen geschoven randvensters) is beschikbaar maar gaf in de metingen geen eenduidig voordeel. */
    private var mode: nl.roeicoach.core.AnalysisMode = nl.roeicoach.core.AnalysisMode.Live

    /** Haal waarop het afspeelscherm begint met "haal herhalen" aan (vanuit een bewaarde sessie); -1 = gewoon beginnen. Wordt door het scherm eenmalig gelezen. */
    var initialLoopStroke = -1

    /** Toont een al bekend resultaat (bijv. een heropende sessie) in het afspeelscherm, optioneel op een haal met herhalen aan. */
    fun showResult(uri: Uri, result: AnalysisResult, loopStroke: Int = -1) {
        releasePlayer()
        job?.cancel()
        initialLoopStroke = loopStroke
        _state.value = GalleryState.Done(uri, result)
    }

    fun reset() {
        exportJob?.cancel(); _export.value = ExportState.Idle
        releasePlayer()
        job?.cancel()
        _state.value = GalleryState.Idle
    }

    /** Video gekozen in de photo picker: eerste beeld laden en een roeier voorstellen. */
    fun onVideoPicked(uri: Uri) {
        releasePlayer()
        job?.cancel()
        job = viewModelScope.launch {
            try {
                val info = withContext(Dispatchers.IO) { VideoDecoder(getApplication(), uri).probe() }
                showFrame(uri, info, minOf(1.0, info.durationSec / 2), null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "video openen mislukt", e)
                _state.value = GalleryState.Failed(R.string.gallery_open_failed, e.message)
            }
        }
    }

    /** Ander beeld als voorbeeld (schuifbalk): de coach zoekt een beeld waarop de roeier goed te zien is. De getikte keuze vervalt. */
    fun onSeekPreview(timeSec: Double) {
        val s = _state.value as? GalleryState.Selecting ?: return
        job?.cancel()
        job = viewModelScope.launch {
            try { showFrame(s.uri, s.video, timeSec, null) } catch (e: CancellationException) { throw e } catch (e: Exception) {
                Log.e(TAG, "beeld laden mislukt", e)
            }
        }
    }

    /** Dezelfde video opnieuw: een andere roeier kiezen. */
    fun reselect(uri: Uri, video: VideoInfo) {
        releasePlayer()
        job?.cancel()
        job = viewModelScope.launch { try { showFrame(uri, video, minOf(1.0, video.durationSec / 2), null) } catch (e: CancellationException) { throw e } catch (e: Exception) { _state.value = GalleryState.Failed(R.string.gallery_open_failed, e.message) } }
    }

    private suspend fun showFrame(uri: Uri, info: VideoInfo, timeSec: Double, tapped: Roi?) {
        val bitmap = withContext(Dispatchers.IO) { loadPreview(uri, timeSec) }
        _state.value = GalleryState.Selecting(uri, bitmap, info, timeSec, tapped, roiIsAuto = true, autoBusy = true, needsTap = null)
        val decision = withContext(Dispatchers.Default) { autoDecide(bitmap, info) }
        (_state.value as? GalleryState.Selecting)?.let {
            if (it.uri == uri && it.timeSec == timeSec && it.roiIsAuto) {
                _state.value = when (decision) {
                    is AutoPick.Decision.Confident -> GalleryState.Selecting(
                        uri, bitmap, info, timeSec, RoiSelection.initialRoiAt(decision.x, decision.y, info.width, info.height), true, false, null,
                    )
                    is AutoPick.Decision.NeedsTap -> GalleryState.Selecting(uri, bitmap, info, timeSec, null, true, false, decision.reason)
                }
            }
        }
    }

    /** De coach tikt op de roeier (genormaliseerde beeldcoördinaten). */
    fun onTap(u: Double, v: Double) {
        val s = _state.value as? GalleryState.Selecting ?: return
        if (s.footMode && s.roi != null) {
            // tweede tik: het voetenbord van de gekozen roeier (blijft in de voetenbord-stand, zodat een tik corrigeren kan)
            _state.value = GalleryState.Selecting(s.uri, s.preview, s.video, s.timeSec, s.roi, s.roiIsAuto, false, null, Pt(u, v), true)
            return
        }
        // een andere roeier kiezen maakt het voetenbord ongeldig
        val roi = RoiSelection.initialRoiAt(u, v, s.video.width, s.video.height)
        _state.value = GalleryState.Selecting(s.uri, s.preview, s.video, s.timeSec, roi, roiIsAuto = false, autoBusy = false, needsTap = null)
    }

    /** Schakelt tussen "tik op de roeier" en "tik op het voetenbord van de roeier" (optioneel, overslaan mag). */
    fun setFootMode(on: Boolean) {
        val s = _state.value as? GalleryState.Selecting ?: return
        if (s.roi == null) return
        _state.value = GalleryState.Selecting(s.uri, s.preview, s.video, s.timeSec, s.roi, s.roiIsAuto, s.autoBusy, s.needsTap, s.footTap, on)
    }

    fun clearFootTap() {
        val s = _state.value as? GalleryState.Selecting ?: return
        _state.value = GalleryState.Selecting(s.uri, s.preview, s.video, s.timeSec, s.roi, s.roiIsAuto, s.autoBusy, s.needsTap, null, false)
    }

    fun startAnalysis() {
        val s = _state.value as? GalleryState.Selecting ?: return
        // zonder keuze (de app twijfelt en de coach tikte niet) wordt niet gegokt
        val roi = s.roi ?: return
        runAnalysis(s.uri, roi, s.timeSec, null, s.footTap)
    }

    fun cancelAnalysis() {
        job?.cancel()
        _state.value = GalleryState.Idle
    }

    /** Debug-run vanuit een intent (alleen in debuggable builds): vast startkader, optioneel andere methode en export naar JSON. */
    var debugExportVideo = false

    fun debugRun(uri: Uri, roi: Roi, startSec: Double, method: StrokeMethod?, exportName: String?, offline: Boolean = false, footTap: Pt? = null) {
        mode = if (offline) nl.roeicoach.core.AnalysisMode.Offline else nl.roeicoach.core.AnalysisMode.Live
        if (method != null) params = VideoAnalyzer.PARAMS.copy(strokes = VideoAnalyzer.PARAMS.strokes.copy(method = method))
        runAnalysis(uri, roi, startSec, exportName, footTap)
    }

    /** Debug: romp-volgen uitzetten (alleen voor vergelijkingen met de situatie voor fase 2c). */
    var debugHullTracking = true

    /** Automatisch bootpunt (zie `analysis/AutoFoot.kt`): standaard aan (besluit coach, fase 3); alleen gebruikt als er geen getikt punt is. Debug: `--es debug_foot off` zet het uit. */
    var debugAutoFoot = true
    var debugHullStride = nl.roeicoach.analysis.HullStep.Stride.Every

    private fun runAnalysis(uri: Uri, roi: Roi, startSec: Double, exportName: String?, footTap: Pt? = null) {
        job?.cancel()
        val startMs = SystemClock.elapsedRealtime()
        _state.value = GalleryState.Analysing(uri, 0, 1, startMs)
        job = viewModelScope.launch {
            val t0 = SystemClock.elapsedRealtime()
            try {
                val result = withContext(Dispatchers.Default) {
                    val raw = VideoAnalyzer.extract(getApplication(), uri, roi, startSec, preferGpu = useGpu, footTap = footTap, hullTracking = debugHullTracking, autoFoot = debugAutoFoot, hullStride = debugHullStride) { done, total ->
                        // alleen bijwerken bij een zichtbare verandering, anders overspoelt het de UI
                        val cur = _state.value
                        if (cur is GalleryState.Analysing && (done == total || done % 5 == 0)) _state.value = GalleryState.Analysing(uri, done, total, startMs)
                    }
                    val r0 = AnalysisResult.compute(displayName(uri), raw, params, mode)
                    withSidecarGps(r0, uri)
                }
                val ms = SystemClock.elapsedRealtime() - t0
                Log.i(TAG, "ANALYSIS_DONE frames=${result.frames.size} strokes=${result.strokeList.size} ms=$ms extractMs=${result.raw.elapsedMs} coreMs=${result.coreMs}")
                if (exportName != null) {
                    val f = File(getApplication<Application>().getExternalFilesDir(null), "export/$exportName.json")
                    withContext(Dispatchers.IO) { DebugExport.write(result, f, ms, getApplication()) }
                    Log.i(TAG, "EXPORT_DONE ${f.absolutePath}")
                }
                _state.value = GalleryState.Done(uri, result)
                saveSession(uri, result, startSec)
                if (debugExportVideo) startExport(nl.roeicoach.export.ExportOptions())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "analyse mislukt", e)
                _state.value = GalleryState.Failed(R.string.gallery_analysis_failed, e.message)
            }
        }
    }

    /** Id van de sessie waarin de laatste analyse is bewaard (null zolang dat loopt of als het bewaren mislukte). */
    var savedSessionId by mutableStateOf<Long?>(null)
        private set

    /** Bewaart de analyse als sessie (Room + ruw bestand) zonder het tonen van het resultaat op te houden. */
    private fun saveSession(uri: Uri, result: AnalysisResult, startSec: Double) {
        savedSessionId = null
        viewModelScope.launch {
            try {
                val app = getApplication<Application>()
                try { app.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { /* niet elke bron kent persistente rechten */ }
                val settings = nl.roeicoach.data.SessionSettings(params.strokes.method, mode, if (useGpu) "GPU" else "CPU", debugHullTracking)
                val thumb = withContext(Dispatchers.IO) { nl.roeicoach.data.SessionRecorder.thumbnail(app, uri, startSec) }
                val id = nl.roeicoach.data.SessionStore(app).save(result, uri.toString(), nl.roeicoach.data.SessionRecorder.SOURCE_GALLERY, settings, thumb)
                savedSessionId = id
                Log.i(TAG, "SESSION_SAVED id=$id strokes=${result.strokeList.size}")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.e(TAG, "sessie bewaren mislukt", e)
            }
        }
    }

    /** Heeft de opname een zijspoor van de live-stand (`sidecars/<naam>.roei.json`), dan komt de GPS daaruit (de analyse zelf wordt altijd opnieuw berekend, zie README). */
    private fun withSidecarGps(r: AnalysisResult, uri: Uri): AnalysisResult {
        return try {
            val base = displayName(uri).substringBeforeLast('.')
            val f = File(File(getApplication<Application>().getExternalFilesDir(null), "sidecars"), "$base.roei.json")
            if (!f.exists()) return r
            val gps = nl.roeicoach.live.SidecarReader.readGpsOnly(f).gps
            if (gps.isEmpty()) r else r.withGps(gps)
        } catch (e: Exception) {
            Log.w(TAG, "zijspoor lezen mislukt", e)
            r
        }
    }

    private fun displayName(uri: Uri): String {
        if (uri.scheme == "file") return File(uri.path ?: "").name
        return try {
            getApplication<Application>().contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            } ?: "video"
        } catch (_: Exception) {
            "video"
        }
    }

    /** Voorbeeldbeeld (alleen voor het aanwijzen; de analyse knipt zelf op volle resolutie uit de gedecodeerde frames). */
    private fun loadPreview(uri: Uri, timeSec: Double): Bitmap {
        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(getApplication(), uri)
            // getScaledFrameAtTime geeft het beeld al gedraaid (zoals getoond); 2000 px zodat een kleine roeier nog te zien is
            return mmr.getScaledFrameAtTime((timeSec * 1e6).toLong(), MediaMetadataRetriever.OPTION_CLOSEST, 2000, 2000) ?: error("Geen beeld")
        } finally {
            mmr.release()
        }
    }

    /** Zoek personen op het volledige voorbeeldbeeld en laat [AutoPick] beslissen of de app zelf mag kiezen. */
    private fun autoDecide(bitmap: Bitmap, info: VideoInfo): AutoPick.Decision = try {
        PoseRunner(getApplication(), mode = RunningMode.IMAGE, numPoses = 5).use { pose ->
            val cands = pose.detect(bitmap, 0).mapNotNull { p ->
                val m = torsoMeasure(p, 0.4, info.width.toDouble(), info.height.toDouble()) ?: return@mapNotNull null
                AutoPick.Candidate(m.x, m.y, m.torsoPx / info.height)
            }
            AutoPick.decide(cands)
        }
    } catch (e: Exception) {
        Log.w(TAG, "automatische roeierkeuze mislukt", e)
        AutoPick.Decision.NeedsTap(AutoPick.NeedsTapReason.NoPerson)
    }

    companion object {
        const val TAG = "RoeiCoach"
    }
}
