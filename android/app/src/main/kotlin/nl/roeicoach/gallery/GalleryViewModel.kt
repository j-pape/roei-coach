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
import nl.roeicoach.analysis.AnalysisResult
import nl.roeicoach.analysis.DebugExport
import nl.roeicoach.analysis.PoseModel
import nl.roeicoach.analysis.PoseUse
import nl.roeicoach.analysis.PoseRunner
import nl.roeicoach.analysis.VideoAnalyzer
import nl.roeicoach.core.withEventDefinition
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
import nl.roeicoach.shared.resources.Res
import nl.roeicoach.shared.resources.gallery_analysis_failed
import nl.roeicoach.shared.resources.gallery_open_failed
import nl.roeicoach.data.save
import nl.roeicoach.data.saveDrone
import nl.roeicoach.live.readGpsOnly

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

    /** Ploeganalyse klaar (fase 5a): de uitkomst per plaats; `sessionId` = de bewaarde ploegsessie (null zolang dat loopt). */
    class CrewDone(val uri: Uri, val crew: nl.roeicoach.analysis.CrewResult, val sessionId: Long? = null, val boatType: String = "") : GalleryState

    /** Drone-analyse klaar (bovenaanzicht, experimenteel); `sessionId` = de bewaarde sessie (null zolang dat loopt of als het bewaren mislukte). */
    class DroneDone(val uri: Uri, val outcome: nl.roeicoach.drone.DroneOutcome, val sessionId: Long? = null) : GalleryState

    /** `messageRes` is een tekst uit strings.xml; `detail` de technische reden. */
    class Failed(val messageRes: org.jetbrains.compose.resources.StringResource, val detail: String?) : GalleryState
}

/** Kijkhoek van de opname: zijaanzicht (standaard) of bovenaanzicht (drone, experimenteel; alleen skiff). */
enum class ViewMode { Side, Top }

/** Een plaats-markering op het eerste beeld: genormaliseerd midden van de romp en of er een detectie op ligt (anders een verwachte plek). */
class SeatMark(val x: Double, val y: Double, val found: Boolean)

/**
 * Plaatskeuze voor een ploeg: bootsoort, de markeringen (0 = slag), de geselecteerde plaats en of de volgende tik een plaats toevoegt. `oar` = de kant van de riem per
 * plaats bij boordroeien (standaard afwisselend, de slag op bakboord); `direction` = richting van de voeten in beeld (+1 = rechts) zodra bekend, voor de uitleg welke kant
 * van de boot naar de camera kijkt.
 */
data class CrewPick(
    val spec: nl.roeicoach.core.BoatSpec, val seats: List<SeatMark>, val selected: Int? = null, val add: Boolean = false, val busy: Boolean = false,
    val oar: List<nl.roeicoach.core.OarSide> = nl.roeicoach.core.defaultOarSides(spec.seats), val direction: Int? = null,
) {
    /** Kant van de riem per plaats, voor een skullende boot altijd `None`. */
    fun oarSides(): List<nl.roeicoach.core.OarSide> = List(seats.size) { if (spec.sweep) oar.getOrNull(it) ?: nl.roeicoach.core.defaultOarSides(it + 1).last() else nl.roeicoach.core.OarSide.None }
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
                if (getApplication<Application>().applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0) file.copyTo(File(getApplication<Application>().getExternalFilesDir(null), file.name), true)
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
    var useGpu by mutableStateOf(nl.roeicoach.ui.AppSettings.get(app).useGpu)
    /** Standaard LIVE (causaal): de offline-modus (heupgemiddelde met naar binnen geschoven randvensters) is beschikbaar maar gaf in de metingen geen eenduidig voordeel. */
    private var mode: nl.roeicoach.core.AnalysisMode = nl.roeicoach.core.AnalysisMode.Live

    /** Haal waarop het afspeelscherm begint met "haal herhalen" aan (vanuit een bewaarde sessie); -1 = gewoon beginnen. Wordt door het scherm eenmalig gelezen. */
    var initialLoopStroke = -1

    /** Videotijd (s) waar de speler bij het openen naartoe springt en dan pauzeert ("toon moment" bij een erg-bevinding); negatief = niets. */
    var initialSeekSec = -1.0

    /** Bewaart de handmatige erg-synchronisatieschuif van een sessie (gezet door de sessielijst bij het afspelen; null = niets bewaren). */
    var ergManualSaver: ((Long, Double) -> Unit)? = null
    fun saveErgManual(sessionId: Long, ms: Double) { ergManualSaver?.invoke(sessionId, ms) }

    /** Toont een al bekend resultaat (bijv. een heropende sessie) in het afspeelscherm, optioneel op een haal met herhalen aan. */
    fun showResult(uri: Uri, result: AnalysisResult, loopStroke: Int = -1) {
        releasePlayer()
        job?.cancel()
        initialLoopStroke = loopStroke
        _state.value = GalleryState.Done(uri, result)
    }

    // ---- kijkhoek: zijaanzicht of bovenaanzicht (drone, experimenteel) ----
    var viewMode by mutableStateOf(ViewMode.Side)
        private set
    /** Bootsoort in het bovenaanzicht: alleen de skiff (1x) wordt geanalyseerd; een ploegboot toont de ploegtekst. */
    var topBoat by mutableStateOf(nl.roeicoach.core.BoatSpec.Single)
        private set
    /** Tik van de coach op de boot in het bovenaanzicht (genormaliseerd in het getoonde beeld). */
    var droneTap by mutableStateOf<Pt?>(null)
        private set

    /** Kiest de kijkhoek; op het selectiescherm wordt het beeld opnieuw getoond (zonder roeierdetectie bij bovenaanzicht: poseherkenning werkt van bovenaf niet). */
    fun setView(m: ViewMode) {
        if (m == viewMode) return
        viewMode = m; crewPick = null; wide = null; topBoat = nl.roeicoach.core.BoatSpec.Single; droneTap = null
        val s = _state.value as? GalleryState.Selecting ?: return
        job?.cancel()
        job = viewModelScope.launch { try { showFrame(s.uri, s.video, s.timeSec, null) } catch (e: CancellationException) { throw e } catch (e: Exception) { Log.e(TAG, "beeld laden mislukt", e) } }
    }

    fun reset() {
        viewMode = ViewMode.Side; topBoat = nl.roeicoach.core.BoatSpec.Single; droneTap = null
        crewPick = null; wide = null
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
                _state.value = GalleryState.Failed(Res.string.gallery_open_failed, e.message)
            }
        }
    }

    /** Ander beeld als voorbeeld (schuifbalk): de coach zoekt een beeld waarop de roeier goed te zien is. De getikte keuze vervalt. */
    fun onSeekPreview(timeSec: Double) {
        val s = _state.value as? GalleryState.Selecting ?: return
        crewPick = null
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
        job = viewModelScope.launch { try { showFrame(uri, video, minOf(1.0, video.durationSec / 2), null) } catch (e: CancellationException) { throw e } catch (e: Exception) { _state.value = GalleryState.Failed(Res.string.gallery_open_failed, e.message) } }
    }

    private suspend fun showFrame(uri: Uri, info: VideoInfo, timeSec: Double, tapped: Roi?) {
        val bitmap = withContext(Dispatchers.IO) { loadPreview(uri, timeSec) }
        if (viewMode == ViewMode.Top) {
            // bovenaanzicht: geen roeierdetectie; de coach tikt op de boot
            _state.value = GalleryState.Selecting(uri, bitmap, info, timeSec, null, roiIsAuto = false, autoBusy = false, needsTap = null)
            return
        }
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

    // ---- ploegkeuze (fase 5a) ----
    var crewPick by mutableStateOf<CrewPick?>(null)
        private set
    private var wide: Pair<Double, List<nl.roeicoach.core.Pose>>? = null

    /** Bootsoort kiezen: 1x = één roeier (gewone stand), anders een ploeg met plaatsvoorstel vanaf de slag (skullen 2x/4x of boordroeien 2-/4-/4+/8+). */
    fun setBoat(spec: nl.roeicoach.core.BoatSpec) {
        if (viewMode == ViewMode.Top) { topBoat = spec; crewPick = null; return }
        if (spec.seats <= 1) { crewPick = null; return }
        val s = _state.value as? GalleryState.Selecting
        val roi = s?.roi
        crewPick = CrewPick(spec, listOf(SeatMark(roi?.let { it.x + it.w / 2 } ?: 0.5, roi?.let { it.y + it.h / 2 } ?: 0.5, roi != null)), 0, false, roi != null)
        if (s != null && roi != null) proposeSeats(s, spec.seats, roi.x + roi.w / 2, roi.y + roi.h / 2)
    }

    /** Wisselt de kant van de riem van een plaats (bakboord / stuurboord); alleen bij boordroeien. */
    fun toggleOar(k: Int) {
        val c = crewPick ?: return
        if (!c.spec.sweep || k !in c.seats.indices) return
        val cur = c.oarSides()
        crewPick = c.copy(oar = cur.mapIndexed { i, o -> if (i == k) (if (o == nl.roeicoach.core.OarSide.Port) nl.roeicoach.core.OarSide.Starboard else nl.roeicoach.core.OarSide.Port) else o })
    }

    private fun proposeSeats(s: GalleryState.Selecting, n: Int, sx: Double, sy: Double) {
        viewModelScope.launch {
            val vw = s.video.width.toDouble(); val vh = s.video.height.toDouble()
            val poses = withContext(Dispatchers.Default) {
                wide?.takeIf { it.first == s.timeSec }?.second ?: try {
                    PoseRunner(getApplication(), PoseModel.forUse(PoseUse.FindPersons), mode = RunningMode.IMAGE, numPoses = 8).use { it.detect(s.preview, 0) }.also { wide = s.timeSec to it }
                } catch (e: Exception) { Log.w(TAG, "plaatsvoorstel mislukt", e); emptyList() }
            }
            // de gekozen slag: de detectie het dichtst bij de tik; daaruit romplengte en richting (naar de voeten)
            val near = poses.minByOrNull { p -> torsoMeasure(p, 0.4, vw, vh)?.let { kotlin.math.hypot((it.x - sx) * vw, (it.y - sy) * vh) } ?: Double.MAX_VALUE }
            val tm = near?.let { torsoMeasure(it, 0.4, vw, vh) }
            val torso = tm?.torsoPx ?: (0.055 * vh)
            val dir = near?.let { poseDirection(it) } ?: 1
            val sxx = tm?.x ?: sx; val syy = tm?.y ?: sy
            val props = nl.roeicoach.core.proposeSeats(poses, sxx, syy, torso, dir, vw, vh, n)
            val cur = crewPick
            if (cur != null && cur.spec.seats == n && (_state.value as? GalleryState.Selecting)?.timeSec == s.timeSec) {
                crewPick = cur.copy(seats = props.map { SeatMark(it.x, it.y, it.found) }, selected = 0, add = false, busy = false, direction = dir)
            }
        }
    }

    /** Richting van de voeten in beeld (+1 = naar rechts) uit knie en heup; de roeiers kijken naar de spiegel, dus de boeg ligt aan de andere kant. */
    private fun poseDirection(p: nl.roeicoach.core.Pose): Int {
        var sum = 0.0
        for (side in nl.roeicoach.core.Side.entries) {
            val i = nl.roeicoach.core.sideIndices(side)
            if (p[i.hip].v >= 0.4 && p[i.knee].v >= 0.4) sum += p[i.knee].x - p[i.hip].x
        }
        return if (sum >= 0) 1 else -1
    }

    fun selectSeat(k: Int?) { crewPick?.let { crewPick = it.copy(selected = k, add = false) } }
    fun addSeatMode() { crewPick?.let { crewPick = it.copy(selected = null, add = true) } }
    fun removeSeat(k: Int) {
        val c = crewPick ?: return
        if (k <= 0 || k >= c.seats.size) return
        crewPick = c.copy(seats = c.seats.filterIndexed { i, _ -> i != k }, oar = c.oarSides().filterIndexed { i, _ -> i != k }, selected = null, add = false, busy = false)
    }

    /** Tik in ploegstand: toevoegen, verplaatsen van de geselecteerde plaats of (slag) een andere slag kiezen. Geeft true als de tik is afgehandeld. */
    private fun onCrewTap(s: GalleryState.Selecting, c: CrewPick, u: Double, v: Double): Boolean {
        if (c.add) { crewPick = c.copy(seats = c.seats + SeatMark(u, v, true), oar = c.oarSides() + nl.roeicoach.core.defaultOarSides(c.seats.size + 1).last(), selected = c.seats.size, add = false, busy = false); return true }
        val k = c.selected
        if (k != null && k > 0) {
            crewPick = c.copy(seats = c.seats.mapIndexed { i, m -> if (i == k) SeatMark(u, v, true) else m }, selected = k, add = false, busy = false)
            return true
        }
        return false
    }

    /** De coach tikt op de roeier (genormaliseerde beeldcoördinaten). */
    fun onTap(u: Double, v: Double) {
        val s = _state.value as? GalleryState.Selecting ?: return
        if (viewMode == ViewMode.Top) {
            droneTap = Pt(u, v)
            _state.value = GalleryState.Selecting(s.uri, s.preview, s.video, s.timeSec, RoiSelection.initialRoiAt(u, v, s.video.width, s.video.height), roiIsAuto = false, autoBusy = false, needsTap = null)
            return
        }
        crewPick?.let { c -> if (onCrewTap(s, c, u, v)) return }
        if (s.footMode && s.roi != null) {
            // tweede tik: het voetenbord van de gekozen roeier (blijft in de voetenbord-stand, zodat een tik corrigeren kan)
            _state.value = GalleryState.Selecting(s.uri, s.preview, s.video, s.timeSec, s.roi, s.roiIsAuto, false, null, Pt(u, v), true)
            return
        }
        // een andere roeier kiezen maakt het voetenbord ongeldig
        val roi = RoiSelection.initialRoiAt(u, v, s.video.width, s.video.height)
        _state.value = GalleryState.Selecting(s.uri, s.preview, s.video, s.timeSec, roi, roiIsAuto = false, autoBusy = false, needsTap = null)
        crewPick?.let { c ->
            crewPick = c.copy(seats = listOf(SeatMark(u, v, true)), selected = 0, add = false, busy = true)
            (_state.value as? GalleryState.Selecting)?.let { proposeSeats(it, c.spec.seats, u, v) }
        }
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
        if (viewMode == ViewMode.Top) {
            val tap = droneTap ?: return
            if (topBoat.seats > 1) return // ploegen: nog niet betrouwbaar in het bovenaanzicht (zie DronePrecheck.CREW_TEXT)
            runDroneAnalysis(s.uri, s.video, s.timeSec, tap)
            return
        }
        val c = crewPick
        if (c != null && c.seats.size >= 2 && !c.busy) {
            // seat 0 = de aangetikte slag (nooit een ongeconfirmeerde gok); de overige markeringen zijn door de coach bevestigd door op "Analyseer" te drukken
            val seeds = c.seats.mapIndexed { k, m -> if (k == 0) roi else RoiSelection.initialRoiAt(m.x, m.y, s.video.width, s.video.height) }
            runCrewAnalysis(s.uri, seeds, s.timeSec, c.spec.id, c.oarSides())
            return
        }
        runAnalysis(s.uri, roi, s.timeSec, null, s.footTap)
    }

    fun cancelAnalysis() {
        job?.cancel()
        _state.value = GalleryState.Idle
    }

    /** Debug-run vanuit een intent (alleen in debuggable builds): vast startkader, optioneel andere methode en export naar JSON. */
    var debugExportVideo = false
    /** Debug: spoor-modus voor de export (`--es debug_trail hand|back`). */
    var debugTrail = nl.roeicoach.core.TrailMode.Normal

    fun debugRun(uri: Uri, roi: Roi, startSec: Double, method: StrokeMethod?, exportName: String?, offline: Boolean = false, footTap: Pt? = null) {
        mode = if (offline) nl.roeicoach.core.AnalysisMode.Offline else nl.roeicoach.core.AnalysisMode.Live
        if (method != null) params = VideoAnalyzer.PARAMS.copy(strokes = VideoAnalyzer.PARAMS.strokes.copy(method = method))
        runAnalysis(uri, roi, startSec, exportName, footTap)
    }

    /** Debug (fase 5a): ploeganalyse zonder UI; zie [CrewDebug]. */
    fun debugCrew(uri: Uri, seeds: List<Roi>, startSec: Double, name: String, offline: Boolean, oar: List<nl.roeicoach.core.OarSide> = emptyList()) {
        job?.cancel()
        job = viewModelScope.launch {
            try { CrewDebug.run(getApplication(), uri, seeds, startSec, name, offline, oar) } catch (e: CancellationException) { throw e } catch (e: Throwable) { Log.e(TAG, "crew-analyse mislukt", e) }
        }
    }

    /** Ploeganalyse (fase 5a): per plaats volgen, de uitkomst per plaats berekenen en als ploegsessie bewaren. */
    fun runCrewAnalysis(uri: Uri, seeds: List<Roi>, startSec: Double, boatType: String, oar: List<nl.roeicoach.core.OarSide> = emptyList()) {
        params = params.withEventDefinition(nl.roeicoach.ui.AppSettings.get(getApplication<Application>()).eventDefinition)
        job?.cancel()
        val startMs = SystemClock.elapsedRealtime()
        _state.value = GalleryState.Analysing(uri, 0, 1, startMs)
        job = viewModelScope.launch {
            try {
                val app = getApplication<Application>()
                val (craw, crew) = withContext(Dispatchers.Default) {
                    val raw = nl.roeicoach.analysis.CrewAnalyzer.extract(app, uri, seeds, startSec, preferGpu = useGpu) { done, total ->
                        val cur = _state.value
                        if (cur is GalleryState.Analysing && (done == total || done % 5 == 0)) _state.value = GalleryState.Analysing(uri, done, total, startMs)
                    }
                    raw to nl.roeicoach.analysis.CrewResult.compute(displayName(uri), raw, params, mode, oar, nl.roeicoach.ui.AppSettings.get(app).defaultHeightOrNull())
                }
                Log.i(TAG, "CREW_ANALYSIS_DONE seats=${crew.seats.size} ms=${SystemClock.elapsedRealtime() - startMs}")
                _state.value = GalleryState.CrewDone(uri, crew, null, boatType)
                try {
                    try { app.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
                    val settings = nl.roeicoach.data.SessionSettings(params.strokes.method, mode, if (useGpu) "GPU" else "CPU", true, params.strokes.eventDefinition)
                    val thumb = withContext(Dispatchers.IO) { nl.roeicoach.data.SessionRecorder.thumbnail(app, uri, startSec) }
                    val id = nl.roeicoach.data.SessionStore(app).save(crew.stroke.result, uri.toString(), nl.roeicoach.data.SessionRecorder.SOURCE_GALLERY, settings, thumb, crewRaw = craw, boatType = boatType, oar = oar, riderHeightCm = nl.roeicoach.ui.AppSettings.get(app).defaultHeightOrNull())
                    savedSessionId = id
                    (_state.value as? GalleryState.CrewDone)?.let { _state.value = GalleryState.CrewDone(it.uri, it.crew, id, boatType) }
                    Log.i(TAG, "SESSION_SAVED id=$id crew=${crew.seats.size}")
                } catch (e: CancellationException) { throw e } catch (e: Throwable) { Log.e(TAG, "ploegsessie bewaren mislukt", e) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "ploeganalyse mislukt", e)
                _state.value = GalleryState.Failed(Res.string.gallery_analysis_failed, e.message)
            }
        }
    }

    /** Maakt het PDF-rapport van de ploegsessie (sessie van de slag + ploegsectie) en opent het deelmenu. */
    /** `references`: de gekozen referentie per groep van de ploeg (index = groep; ontbrekend = slag van de groep). */
    fun shareCrewReport(s: GalleryState.CrewDone, highlight: Int? = null, references: List<nl.roeicoach.analysis.CrewReference> = emptyList()) {
        val id = s.sessionId ?: return
        viewModelScope.launch {
            try {
                val app = getApplication<Application>()
                val file = withContext(Dispatchers.Default) {
                    val o = nl.roeicoach.data.SessionStore(app).open(id) ?: error("sessie niet gevonden")
                    val d = o.derived
                    val texts = nl.roeicoach.sessions.Texts(app, d.torsoMeters, d.torsoFromHeight)
                    val dir = File(app.cacheDir, "shared").apply { mkdirs() }
                    val f = File(dir, "ploeg-${s.boatType}-rapport.pdf")
                    nl.roeicoach.sessions.ReportPdf.write(f, o, null, null, emptyList(), texts, s.crew, highlight, references)
                    if (app.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0) f.copyTo(File(app.getExternalFilesDir(null), "ploeg-${s.boatType}-rapport.pdf"), true)
                    f
                }
                Log.i(TAG, "CREW_REPORT_DONE ${file.length()}")
                val uri = androidx.core.content.FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file)
                val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply { type = "application/pdf"; putExtra(android.content.Intent.EXTRA_STREAM, uri); clipData = android.content.ClipData.newRawUri("", uri); addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                app.startActivity(android.content.Intent.createChooser(send, "Rapport delen").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (e: CancellationException) { throw e } catch (e: Throwable) { Log.e(TAG, "ploegrapport mislukt", e) }
        }
    }

    /** Bezig met het herberekenen van een ploeganalyse na het wijzigen van de riemkant. */
    var crewRecomputing by mutableStateOf(false)
        private set

    /**
     * Zet de kant van de riem (bakboord of stuurboord) van een plaats en rekent alleen de kern opnieuw uit de bewaarde ruwe gegevens (geen video opnieuw analyseren).
     * De keuze wordt bij de sessie bewaard. Alleen voor een bewaarde ploegsessie met boordroeien.
     */
    fun setCrewOarSide(s: GalleryState.CrewDone, seat: Int, side: nl.roeicoach.core.OarSide) {
        val id = s.sessionId ?: return
        if (crewRecomputing) return
        crewRecomputing = true
        viewModelScope.launch {
            try {
                val store = nl.roeicoach.data.SessionStore(getApplication())
                store.setSeatOar(id, seat, side)
                val c = store.openCrew(id)
                val cur = _state.value
                if (c != null && cur is GalleryState.CrewDone && cur.sessionId == id) _state.value = GalleryState.CrewDone(cur.uri, c.crew, id, cur.boatType)
                Log.i(TAG, "CREW_SIDE_RECOMPUTED seat=$seat side=${side.id}")
            } catch (e: CancellationException) { throw e } catch (e: Throwable) { Log.e(TAG, "riemkant wijzigen mislukt", e) } finally { crewRecomputing = false }
        }
    }

    /** Toont een heropende ploegsessie. */
    fun showCrew(uri: Uri, crew: nl.roeicoach.analysis.CrewResult, sessionId: Long, boatType: String) {
        releasePlayer(); job?.cancel()
        _state.value = GalleryState.CrewDone(uri, crew, sessionId, boatType)
    }

    /** Drone-analyse (bovenaanzicht, experimenteel): twee passes over de video, voorcontrole, bewaren als sessie en tonen. Voortgang loopt via [GalleryState.Analysing]. */
    fun runDroneAnalysis(uri: Uri, info: VideoInfo, startSec: Double, tap: Pt) {
        job?.cancel()
        val startMs = SystemClock.elapsedRealtime()
        _state.value = GalleryState.Analysing(uri, 0, 1, startMs)
        job = viewModelScope.launch {
            try {
                val app = getApplication<Application>()
                val outcome = withContext(Dispatchers.Default) {
                    nl.roeicoach.drone.DroneRunner.run(app, uri, info, displayName(uri), startSec, tap, "1x") { done, total ->
                        val cur = _state.value
                        if (cur is GalleryState.Analysing && (done == total || done % 20 == 0)) _state.value = GalleryState.Analysing(uri, done, total, startMs)
                    }
                }
                val r = outcome.result
                Log.i(TAG, "DRONE_ANALYSIS_DONE ms=${outcome.elapsedMs} frames=${r.times.size} fps=${r.fps} precheck=${r.precheck.level} spm=${r.spm} pxPerM=${"%.1f".format(java.util.Locale.US, r.rig.sigma)} reasons=${r.precheck.reasons}")
                logDroneSummary(outcome)
                _state.value = GalleryState.DroneDone(uri, outcome, null)
                try {
                    try { app.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
                    val thumb = withContext(Dispatchers.IO) { nl.roeicoach.data.SessionRecorder.thumbnail(app, uri, startSec) }
                    val id = nl.roeicoach.data.SessionStore(app).saveDrone(outcome, uri.toString(), thumb)
                    savedSessionId = id
                    (_state.value as? GalleryState.DroneDone)?.let { _state.value = GalleryState.DroneDone(it.uri, it.outcome, id) }
                    Log.i(TAG, "SESSION_SAVED id=$id drone")
                } catch (e: CancellationException) { throw e } catch (e: Throwable) { Log.e(TAG, "dronesessie bewaren mislukt", e) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.e(TAG, "drone-analyse mislukt", e)
                _state.value = GalleryState.Failed(Res.string.gallery_analysis_failed, e.message)
            }
        }
    }

    /** Samenvatting van de drone-analyse in de logcat (voor de vergelijking met het lab: `DRONE_SUMMARY ...`). */
    private fun logDroneSummary(o: nl.roeicoach.drone.DroneOutcome) {
        val r = o.result
        val f = { x: Double? -> if (x == null) "-" else "%.2f".format(java.util.Locale.US, x) }
        val s = r.seats.firstOrNull()
        Log.i(TAG, "DRONE_SUMMARY spm=${f(r.spm)} spmAuto=${f(r.spmAuto)} catch=${f(s?.catchDeg?.mean)} finish=${f(s?.finishDeg?.mean)} arc=${f(s?.arcDeg?.mean)} strokes=${s?.strokes} " +
            "sym=${f(r.symmetry.firstOrNull()?.rms)}/${f(r.symmetry.firstOrNull()?.meanDiff)} headingSd=${f(r.heading?.sdDeg)} precheck=${r.precheck.level} px/m=${f(r.rig.sigma)}")
    }

    /** Toont een heropende drone-sessie. */
    fun showDrone(uri: Uri, outcome: nl.roeicoach.drone.DroneOutcome, sessionId: Long) {
        releasePlayer(); job?.cancel()
        viewMode = ViewMode.Top
        _state.value = GalleryState.DroneDone(uri, outcome, sessionId)
    }

    /** Maakt het PDF-rapport van de drone-analyse en opent het deelmenu. */
    fun shareDroneReport(s: GalleryState.DroneDone) {
        viewModelScope.launch {
            try {
                val app = getApplication<Application>()
                val file = withContext(Dispatchers.Default) {
                    val dir = File(app.cacheDir, "shared").apply { mkdirs() }
                    val base = s.outcome.fileName.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9_-]"), "_")
                    val f = File(dir, "$base-drone-rapport.pdf")
                    nl.roeicoach.drone.DroneReportPdf.write(f, s.outcome)
                    if (app.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0) f.copyTo(File(app.getExternalFilesDir(null), "$base-drone-rapport.pdf"), true)
                    f
                }
                Log.i(TAG, "DRONE_REPORT_DONE ${file.length()}")
                val uri = androidx.core.content.FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file)
                val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply { type = "application/pdf"; putExtra(android.content.Intent.EXTRA_STREAM, uri); clipData = android.content.ClipData.newRawUri("", uri); addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                app.startActivity(android.content.Intent.createChooser(send, "Rapport delen").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (e: CancellationException) { throw e } catch (e: Throwable) { Log.e(TAG, "dronerapport mislukt", e) }
        }
    }

    /** Debug: open het selectiescherm voor een bestand zonder photo picker (voor de test van de plaatskeuze via adb). `top` = bovenaanzicht (drone), `timeSec` = beginbeeld. */
    fun debugSelect(uri: Uri, top: Boolean = false, timeSec: Double = 1.0) {
        if (top) viewMode = ViewMode.Top
        job?.cancel()
        job = viewModelScope.launch {
            try {
                val info = withContext(Dispatchers.IO) { VideoDecoder(getApplication(), uri).probe() }
                showFrame(uri, info, timeSec, null)
            } catch (e: CancellationException) { throw e } catch (e: Exception) { Log.e(TAG, "debugSelect mislukt", e) }
        }
    }

    /** Debug: romp-volgen uitzetten (alleen voor vergelijkingen met de situatie voor fase 2c). */
    var debugHullTracking = true

    /** Automatisch bootpunt (zie `analysis/AutoFoot.kt`): standaard aan (besluit coach, fase 3); alleen gebruikt als er geen getikt punt is. Debug: `--es debug_foot off` zet het uit. */
    var debugAutoFoot = true
    var debugHullStride = nl.roeicoach.analysis.HullStep.Stride.Every

    private fun runAnalysis(uri: Uri, roi: Roi, startSec: Double, exportName: String?, footTap: Pt? = null) {
        params = params.withEventDefinition(nl.roeicoach.ui.AppSettings.get(getApplication<Application>()).eventDefinition)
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
                if (debugExportVideo) startExport(nl.roeicoach.export.ExportOptions(trail = debugTrail))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "analyse mislukt", e)
                _state.value = GalleryState.Failed(Res.string.gallery_analysis_failed, e.message)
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
                val settings = nl.roeicoach.data.SessionSettings(params.strokes.method, mode, if (useGpu) "GPU" else "CPU", debugHullTracking, params.strokes.eventDefinition)
                val thumb = withContext(Dispatchers.IO) { nl.roeicoach.data.SessionRecorder.thumbnail(app, uri, startSec) }
                val id = nl.roeicoach.data.SessionStore(app).save(result, uri.toString(), nl.roeicoach.data.SessionRecorder.SOURCE_GALLERY, settings, thumb, riderHeightCm = nl.roeicoach.ui.AppSettings.get(app).defaultHeightOrNull())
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
        PoseRunner(getApplication(), PoseModel.forUse(PoseUse.FindPersons), mode = RunningMode.IMAGE, numPoses = 5).use { pose ->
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
