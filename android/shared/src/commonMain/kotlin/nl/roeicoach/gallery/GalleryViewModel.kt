package nl.roeicoach.gallery

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nl.roeicoach.analysis.AnalysisResult
import nl.roeicoach.analysis.CrewRaw
import nl.roeicoach.analysis.CrewResult
import nl.roeicoach.analysis.HullStep
import nl.roeicoach.analysis.PoseUse
import nl.roeicoach.core.AnalysisMode
import nl.roeicoach.core.AnalysisParams
import nl.roeicoach.core.DEFAULT_PARAMS
import nl.roeicoach.core.Pt
import nl.roeicoach.core.Roi
import nl.roeicoach.core.StrokeMethod
import nl.roeicoach.core.torsoMeasure
import nl.roeicoach.core.withEventDefinition
import nl.roeicoach.data.SessionSettings
import nl.roeicoach.data.SessionStore
import nl.roeicoach.export.ExportOptions
import nl.roeicoach.shared.resources.Res
import nl.roeicoach.shared.resources.gallery_analysis_failed
import nl.roeicoach.shared.resources.gallery_open_failed
import nl.roeicoach.ui.AppSettings
import nl.roeicoach.ui.elapsedMs
import nl.roeicoach.ui.fmt
import nl.roeicoach.ui.logError
import nl.roeicoach.ui.logInfo
import nl.roeicoach.ui.logWarn
import nl.roeicoach.video.AutoPick
import nl.roeicoach.video.RoiSelection
import nl.roeicoach.video.VideoInfo

/** Een drone-uitkomst, ondoorzichtig voor de gedeelde code: de drone-modus blijft in :app (niet in de eerste iOS-versie). `DroneOutcome` implementeert dit. */
interface DroneHandle

/**
 * De speler van een video, losgemaakt van Media3. Android: `ExoVideoPlayer` (ExoPlayer, in :app). iOS: `IosVideoPlayer` (AVPlayer). Zonder echte speler (de nepdata zonder videobestand) draait [ClockVideoPlayer]
 * een eigen klok, zodat de overlay, het scrubben en het herhalen werken op een egale achtergrond.
 */
interface VideoPlayer {
    val positionMs: Long
    val isPlaying: Boolean
    var playWhenReady: Boolean
    val speed: Float
    fun setSpeed(speed: Float)
    var repeatAll: Boolean
    val isEnded: Boolean
    /**
     * Seeks to [ms]. [exact] false is for scrubbing: a fast seek to a nearby keyframe or quick frame. [onDone] is called when the seek has finished (on the main thread; also when it was superseded by a newer seek).
     */
    fun seekToMs(ms: Long, exact: Boolean, onDone: () -> Unit)
    /** Exact seek (programmatic jumps, stroke step, loop). */
    fun seekToMs(ms: Long) = seekToMs(ms, true) {}
    fun play() { playWhenReady = true }
    fun pause() { playWhenReady = false }
    fun release()
}

/** Speler zonder beeld met een eigen klok (zie [VideoPlayer]). Begint gepauzeerd op 0. */
class ClockVideoPlayer(private val durationMs: Long) : VideoPlayer {
    private var basePos = 0L
    private var baseTime = elapsedMs()
    private var playing = false
    private var rate = 1f
    private var repeat = false

    private fun now(): Long {
        if (!playing) return basePos
        val raw = basePos + ((elapsedMs() - baseTime) * rate).toLong()
        if (durationMs <= 0) return raw
        if (raw < durationMs) return raw
        if (repeat) return raw % durationMs
        return durationMs
    }

    private fun rebase() { basePos = now(); baseTime = elapsedMs() }

    override val positionMs: Long get() = now()
    override val isEnded: Boolean get() = durationMs > 0 && !repeat && now() >= durationMs
    override val isPlaying: Boolean get() = playing && !isEnded
    override var playWhenReady: Boolean
        get() = playing
        set(v) { if (v != playing) { rebase(); playing = v } }
    override val speed: Float get() = rate
    override fun setSpeed(speed: Float) { rebase(); rate = speed }
    override var repeatAll: Boolean
        get() = repeat
        set(v) { rebase(); repeat = v }
    override fun seekToMs(ms: Long, exact: Boolean, onDone: () -> Unit) { basePos = ms.coerceIn(0L, if (durationMs > 0) durationMs else ms); baseTime = elapsedMs(); onDone() }
    override fun release() { playing = false }
}

/** Een geëxporteerde analysevideo: waar hij staat en hoe groot hij is. */
class ExportedVideo(val path: String, val sizeBytes: Long)

/** Alles wat de analyse van één roeier nodig heeft (de gedeelde code kent MediaPipe en het decoderen niet). */
class RiderRequest(
    val uri: String, val roi: Roi, val startSec: Double, val preferGpu: Boolean, val footTap: Pt?, val hullTracking: Boolean, val autoFoot: Boolean,
    val hullStride: HullStep.Stride, val params: AnalysisParams, val mode: AnalysisMode,
)

/**
 * Wat het platform voor de galerij levert (fase 9b-6). Android: de bestaande code (ExoPlayer, MediaPipe, MediaCodec, MediaStore, FileProvider) in `AndroidGalleryHost` (:app).
 * iOS: voorlopig niets echts; video kiezen komt in 9c-1, analyseren in 9c-2, pdf en delen in 9c-3 (`IosGalleryHost`: de analyse-opdrachten melden "niet beschikbaar").
 */
interface GalleryHost {
    /** Alleen in debuggable builds: toont de analyse-info standaard uitgeklapt en maakt de debug-ingangen mogelijk. */
    val isDebuggable: Boolean

    /** Tekst met de technische gegevens van een analyse (voor "kopieer analyse-info"). */
    fun analysisInfo(result: AnalysisResult): String

    /** Kunnen er video's geanalyseerd worden (decoderen en MediaPipe)? */
    val canAnalyse: Boolean

    /** Is de drone-modus (bovenaanzicht) beschikbaar? Niet in de eerste iOS-versie. */
    val supportsDrone: Boolean

    /** Kan de analysevideo (MP4 met overlay) geëxporteerd worden? Niet in de eerste iOS-versie. */
    val canExport: Boolean

    /** The name to show for a chosen video (iOS: the original name, since the copy is named after a UUID); null: the screen's own title. */
    fun videoName(uri: String): String? = null

    /** Een speler voor de video; `durationSec` is de duur volgens de analyse (voor spelers zonder echt beeld). `muted` voor de inset-speler. */
    fun createPlayer(uri: String, durationSec: Double, muted: Boolean): VideoPlayer

    // ---- video kiezen en het voorbeeldbeeld ----
    suspend fun probe(uri: String): VideoInfo
    suspend fun previewFrame(uri: String, timeSec: Double): ImageBitmap
    suspend fun autoDecide(preview: ImageBitmap, info: VideoInfo): AutoPick.Decision

    /** Zoekt tot `max` personen op het beeld (voor het plaatsvoorstel van een ploeg). */
    suspend fun findPoses(preview: ImageBitmap, max: Int): List<nl.roeicoach.core.Pose>

    // ---- analyseren ----
    suspend fun analyseRider(req: RiderRequest, onProgress: (done: Int, total: Int) -> Unit): AnalysisResult
    suspend fun analyseCrew(uri: String, seeds: List<Roi>, startSec: Double, preferGpu: Boolean, params: AnalysisParams, mode: AnalysisMode, oar: List<nl.roeicoach.core.OarSide>, heightCm: Int?, onProgress: (done: Int, total: Int) -> Unit): Pair<CrewRaw, CrewResult>
    suspend fun analyseDrone(uri: String, info: VideoInfo, startSec: Double, tap: Pt, onProgress: (done: Int, total: Int) -> Unit): DroneHandle

    /** Alleen voor de debug-ingang (adb): schrijft de uitkomst naar JSON. */
    suspend fun debugExport(result: AnalysisResult, exportName: String, elapsedMs: Long) {}

    /** Alleen voor de debug-ingang (adb): ploeganalyse zonder scherm. */
    suspend fun debugCrew(uri: String, seeds: List<Roi>, startSec: Double, name: String, offline: Boolean, oar: List<nl.roeicoach.core.OarSide>) {}

    // ---- bewaren ----
    /** Een JPEG-miniatuur van het beeld op `startSec` (en onthoudt de leestoestemming voor de video); null als dat niet lukt. */
    suspend fun thumbnail(uri: String, startSec: Double): ByteArray?
    suspend fun saveDrone(store: SessionStore, handle: DroneHandle, uri: String, startSec: Double): Long

    // ---- delen en exporteren ----
    /** Maakt het pdf-rapport van een ploegsessie en opent het deelmenu; gooit een fout als het niet lukt. */
    suspend fun shareCrewReport(store: SessionStore, sessionId: Long, boatType: String, crew: CrewResult, highlight: Int?, references: List<nl.roeicoach.analysis.CrewReference>)
    suspend fun shareDroneReport(handle: DroneHandle)
    suspend fun exportVideo(uri: String, result: AnalysisResult, opts: ExportOptions, onProgress: (done: Int, total: Int) -> Unit): ExportedVideo
}

/** Stand van de MP4-export (leeft in de ViewModel, dus ook na draaien van het scherm). */
sealed interface ExportState {
    data object Idle : ExportState
    class Running(val done: Int, val total: Int, val startMs: Long) : ExportState
    class Done(val path: String, val sizeBytes: Long, val elapsedMs: Long, val shared: Boolean = false) : ExportState
    class Failed(val detail: String?) : ExportState
}

sealed interface GalleryState {
    data object Idle : GalleryState

    /** Eerste beeld getoond; de coach tikt op de roeier. `roi` = het startkader (automatisch gekozen of door een tik). */
    class Selecting(
        val uri: String,
        val preview: ImageBitmap,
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

    /** Alleen als een platform niet kan analyseren (terugval; sinds 9c-2 kan iOS dat wel): de gekozen video wordt zonder analyse getoond, met een melding. */
    class Viewing(val uri: String, val video: VideoInfo, val name: String? = null) : GalleryState

    class Analysing(val uri: String, val done: Int, val total: Int, val startMs: Long = 0L) : GalleryState

    class Done(val uri: String, val result: AnalysisResult) : GalleryState

    /** Ploeganalyse klaar (fase 5a): de uitkomst per plaats; `sessionId` = de bewaarde ploegsessie (null zolang dat loopt). */
    class CrewDone(val uri: String, val crew: CrewResult, val sessionId: Long? = null, val boatType: String = "") : GalleryState

    /** Drone-analyse klaar (bovenaanzicht, experimenteel); `sessionId` = de bewaarde sessie (null zolang dat loopt of als het bewaren mislukte). */
    class DroneDone(val uri: String, val outcome: DroneHandle, val sessionId: Long? = null) : GalleryState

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

class GalleryViewModel(val store: SessionStore, val host: GalleryHost, val settings: AppSettings) : ViewModel() {
    private val _state = MutableStateFlow<GalleryState>(GalleryState.Idle)
    val state: StateFlow<GalleryState> = _state.asStateFlow()
    private var job: Job? = null
    private var exportJob: Job? = null
    private val _export = MutableStateFlow<ExportState>(ExportState.Idle)
    val exportState: StateFlow<ExportState> = _export.asStateFlow()

    private var player: VideoPlayer? = null
    private var playerUri: String? = null
    private var insetPlayer: VideoPlayer? = null

    /** De player leeft hier, zodat hij het draaien van het scherm overleeft (positie en spelen/pauze blijven behouden). */
    fun playerFor(uri: String, durationSec: Double = 0.0): VideoPlayer {
        player?.let { if (playerUri == uri) return it }
        releasePlayer()
        val p = host.createPlayer(uri, durationSec, false)
        player = p
        playerUri = uri
        return p
    }

    /** Tweede player (zonder geluid) voor de volgcamera-inset; het afspeelscherm houdt hem gelijk met de hoofdplayer. */
    fun insetPlayerFor(uri: String, durationSec: Double = 0.0): VideoPlayer {
        insetPlayer?.let { if (playerUri == uri) return it }
        insetPlayer?.release()
        return host.createPlayer(uri, durationSec, true).also { insetPlayer = it }
    }

    private fun releasePlayer() {
        insetPlayer?.release()
        insetPlayer = null
        player?.release()
        player = null
        playerUri = null
    }

    /** Exporteert de analysevideo naar een MP4 in de cache; voortgang en annuleren via [exportState] en [cancelExport]. */
    fun startExport(opts: ExportOptions) {
        val d = _state.value as? GalleryState.Done ?: return
        if (_export.value is ExportState.Running) return
        val startMs = elapsedMs()
        _export.value = ExportState.Running(0, d.result.frames.size, startMs)
        exportJob = viewModelScope.launch {
            try {
                val out = withContext(Dispatchers.Default) {
                    host.exportVideo(d.uri, d.result, opts) { done, total ->
                        if (done % 5 == 0 || done == total) _export.value = ExportState.Running(done, total, startMs)
                    }
                }
                val ms = elapsedMs() - startMs
                logInfo(TAG, "EXPORT_VIDEO_DONE ${out.path} bytes=${out.sizeBytes} ms=$ms")
                _export.value = ExportState.Done(out.path, out.sizeBytes, ms)
            } catch (e: CancellationException) {
                _export.value = ExportState.Idle
                throw e
            } catch (e: Throwable) {
                logError(TAG, "export mislukt", e)
                _export.value = ExportState.Failed(e.message)
            }
        }
    }

    fun cancelExport() { exportJob?.cancel(); _export.value = ExportState.Idle }
    fun dismissExport() { if (_export.value !is ExportState.Running) _export.value = ExportState.Idle }
    fun markShared() { (_export.value as? ExportState.Done)?.let { _export.value = ExportState.Done(it.path, it.sizeBytes, it.elapsedMs, true) } }

    override fun onCleared() = releasePlayer()

    /** Staat de galerij-stand open (blijft bij draaien van het scherm behouden). */
    var galleryOpen by mutableStateOf(false)

    /** Parameters van de analyse; in debug te wisselen (hand/cycle) voor de vergelijking met het lab. */
    private var params: AnalysisParams = DEFAULT_PARAMS

    /** Pose-delegate: GPU proberen (met automatische terugval op CPU). Standaard CPU: de GPU-delegate rekent in float16 en kan de landmarks iets veranderen. */
    var useGpu by mutableStateOf(settings.useGpu)
    /** Standaard LIVE (causaal): de offline-modus (heupgemiddelde met naar binnen geschoven randvensters) is beschikbaar maar gaf in de metingen geen eenduidig voordeel. */
    private var mode: AnalysisMode = AnalysisMode.Live

    /** Haal waarop het afspeelscherm begint met "haal herhalen" aan (vanuit een bewaarde sessie); -1 = gewoon beginnen. Wordt door het scherm eenmalig gelezen. */
    var initialLoopStroke = -1

    /** Videotijd (s) waar de speler bij het openen naartoe springt en dan pauzeert ("toon moment" bij een erg-bevinding); negatief = niets. */
    var initialSeekSec = -1.0

    /** Bewaart de handmatige erg-synchronisatieschuif van een sessie (gezet door de sessielijst bij het afspelen; null = niets bewaren). */
    var ergManualSaver: ((Long, Double) -> Unit)? = null
    fun saveErgManual(sessionId: Long, ms: Double) { ergManualSaver?.invoke(sessionId, ms) }

    /** Toont een al bekend resultaat (bijv. een heropende sessie) in het afspeelscherm, optioneel op een haal met herhalen aan. */
    fun showResult(uri: String, result: AnalysisResult, loopStroke: Int = -1) {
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
        job = viewModelScope.launch { try { showFrame(s.uri, s.video, s.timeSec, null) } catch (e: CancellationException) { throw e } catch (e: Exception) { logError(TAG, "beeld laden mislukt", e) } }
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
    fun onVideoPicked(uri: String) {
        releasePlayer()
        job?.cancel()
        job = viewModelScope.launch {
            try {
                val info = withContext(Dispatchers.IO) { host.probe(uri) }
                if (!host.canAnalyse) {
                    // geen analyse op dit platform (terugval; iOS kan sinds 9c-2 analyseren): de video is wel te bekijken
                    _state.value = GalleryState.Viewing(uri, info, host.videoName(uri))
                    return@launch
                }
                showFrame(uri, info, minOf(1.0, info.durationSec / 2), null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logError(TAG, "video openen mislukt", e)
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
                logError(TAG, "beeld laden mislukt", e)
            }
        }
    }

    /** Dezelfde video opnieuw: een andere roeier kiezen. */
    fun reselect(uri: String, video: VideoInfo) {
        releasePlayer()
        job?.cancel()
        job = viewModelScope.launch { try { showFrame(uri, video, minOf(1.0, video.durationSec / 2), null) } catch (e: CancellationException) { throw e } catch (e: Exception) { _state.value = GalleryState.Failed(Res.string.gallery_open_failed, e.message) } }
    }

    private suspend fun showFrame(uri: String, info: VideoInfo, timeSec: Double, tapped: Roi?) {
        val bitmap = withContext(Dispatchers.IO) { host.previewFrame(uri, timeSec) }
        if (viewMode == ViewMode.Top) {
            // bovenaanzicht: geen roeierdetectie; de coach tikt op de boot
            _state.value = GalleryState.Selecting(uri, bitmap, info, timeSec, null, roiIsAuto = false, autoBusy = false, needsTap = null)
            return
        }
        _state.value = GalleryState.Selecting(uri, bitmap, info, timeSec, tapped, roiIsAuto = true, autoBusy = true, needsTap = null)
        val decision = withContext(Dispatchers.Default) { host.autoDecide(bitmap, info) }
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
                    host.findPoses(s.preview, 8).also { wide = s.timeSec to it }
                } catch (e: Exception) { logWarn(TAG, "plaatsvoorstel mislukt", e); emptyList() }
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

    fun debugRun(uri: String, roi: Roi, startSec: Double, method: StrokeMethod?, exportName: String?, offline: Boolean = false, footTap: Pt? = null) {
        mode = if (offline) AnalysisMode.Offline else AnalysisMode.Live
        if (method != null) params = DEFAULT_PARAMS.copy(strokes = DEFAULT_PARAMS.strokes.copy(method = method))
        runAnalysis(uri, roi, startSec, exportName, footTap)
    }

    /** Debug (fase 5a): ploeganalyse zonder UI. */
    fun debugCrew(uri: String, seeds: List<Roi>, startSec: Double, name: String, offline: Boolean, oar: List<nl.roeicoach.core.OarSide> = emptyList()) {
        job?.cancel()
        job = viewModelScope.launch {
            try { host.debugCrew(uri, seeds, startSec, name, offline, oar) } catch (e: CancellationException) { throw e } catch (e: Throwable) { logError(TAG, "crew-analyse mislukt", e) }
        }
    }

    /** Ploeganalyse (fase 5a): per plaats volgen, de uitkomst per plaats berekenen en als ploegsessie bewaren. */
    fun runCrewAnalysis(uri: String, seeds: List<Roi>, startSec: Double, boatType: String, oar: List<nl.roeicoach.core.OarSide> = emptyList()) {
        params = params.withEventDefinition(settings.eventDefinition)
        job?.cancel()
        val startMs = elapsedMs()
        _state.value = GalleryState.Analysing(uri, 0, 1, startMs)
        job = viewModelScope.launch {
            try {
                val (craw, crew) = withContext(Dispatchers.Default) {
                    host.analyseCrew(uri, seeds, startSec, useGpu, params, mode, oar, settings.defaultHeightOrNull()) { done, total ->
                        val cur = _state.value
                        if (cur is GalleryState.Analysing && (done == total || done % 5 == 0)) _state.value = GalleryState.Analysing(uri, done, total, startMs)
                    }
                }
                logInfo(TAG, "CREW_ANALYSIS_DONE seats=${crew.seats.size} ms=${elapsedMs() - startMs}")
                _state.value = GalleryState.CrewDone(uri, crew, null, boatType)
                try {
                    val sessionSettings = SessionSettings(params.strokes.method, mode, if (useGpu) "GPU" else "CPU", true, params.strokes.eventDefinition)
                    val thumb = withContext(Dispatchers.IO) { host.thumbnail(uri, startSec) }
                    val id = store.save(crew.stroke.result, uri, SOURCE_GALLERY, sessionSettings, thumb, crewRaw = craw, boatType = boatType, oar = oar, riderHeightCm = settings.defaultHeightOrNull())
                    savedSessionId = id
                    (_state.value as? GalleryState.CrewDone)?.let { _state.value = GalleryState.CrewDone(it.uri, it.crew, id, boatType) }
                    logInfo(TAG, "SESSION_SAVED id=$id crew=${crew.seats.size}")
                } catch (e: CancellationException) { throw e } catch (e: Throwable) { logError(TAG, "ploegsessie bewaren mislukt", e) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logError(TAG, "ploeganalyse mislukt", e)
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
                host.shareCrewReport(store, id, s.boatType, s.crew, highlight, references)
            } catch (e: CancellationException) { throw e } catch (e: Throwable) { logError(TAG, "ploegrapport mislukt", e) }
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
                store.setSeatOar(id, seat, side)
                val c = store.openCrew(id)
                val cur = _state.value
                if (c != null && cur is GalleryState.CrewDone && cur.sessionId == id) _state.value = GalleryState.CrewDone(cur.uri, c.crew, id, cur.boatType)
                logInfo(TAG, "CREW_SIDE_RECOMPUTED seat=$seat side=${side.id}")
            } catch (e: CancellationException) { throw e } catch (e: Throwable) { logError(TAG, "riemkant wijzigen mislukt", e) } finally { crewRecomputing = false }
        }
    }

    /** Toont een heropende ploegsessie. */
    fun showCrew(uri: String, crew: CrewResult, sessionId: Long, boatType: String) {
        releasePlayer(); job?.cancel()
        _state.value = GalleryState.CrewDone(uri, crew, sessionId, boatType)
    }

    /** Drone-analyse (bovenaanzicht, experimenteel): twee passes over de video, voorcontrole, bewaren als sessie en tonen. Voortgang loopt via [GalleryState.Analysing]. */
    fun runDroneAnalysis(uri: String, info: VideoInfo, startSec: Double, tap: Pt) {
        job?.cancel()
        val startMs = elapsedMs()
        _state.value = GalleryState.Analysing(uri, 0, 1, startMs)
        job = viewModelScope.launch {
            try {
                val outcome = withContext(Dispatchers.Default) {
                    host.analyseDrone(uri, info, startSec, tap) { done, total ->
                        val cur = _state.value
                        if (cur is GalleryState.Analysing && (done == total || done % 20 == 0)) _state.value = GalleryState.Analysing(uri, done, total, startMs)
                    }
                }
                _state.value = GalleryState.DroneDone(uri, outcome, null)
                try {
                    val id = host.saveDrone(store, outcome, uri, startSec)
                    savedSessionId = id
                    (_state.value as? GalleryState.DroneDone)?.let { _state.value = GalleryState.DroneDone(it.uri, it.outcome, id) }
                    logInfo(TAG, "SESSION_SAVED id=$id drone")
                } catch (e: CancellationException) { throw e } catch (e: Throwable) { logError(TAG, "dronesessie bewaren mislukt", e) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                logError(TAG, "drone-analyse mislukt", e)
                _state.value = GalleryState.Failed(Res.string.gallery_analysis_failed, e.message)
            }
        }
    }

    /** Toont een heropende drone-sessie. */
    fun showDrone(uri: String, outcome: DroneHandle, sessionId: Long) {
        releasePlayer(); job?.cancel()
        viewMode = ViewMode.Top
        _state.value = GalleryState.DroneDone(uri, outcome, sessionId)
    }

    /** Maakt het PDF-rapport van de drone-analyse en opent het deelmenu. */
    fun shareDroneReport(s: GalleryState.DroneDone) {
        viewModelScope.launch {
            try {
                host.shareDroneReport(s.outcome)
            } catch (e: CancellationException) { throw e } catch (e: Throwable) { logError(TAG, "dronerapport mislukt", e) }
        }
    }

    /** Debug: open het selectiescherm voor een bestand zonder photo picker (voor de test van de plaatskeuze via adb). `top` = bovenaanzicht (drone), `timeSec` = beginbeeld. */
    fun debugSelect(uri: String, top: Boolean = false, timeSec: Double = 1.0) {
        if (top) viewMode = ViewMode.Top
        job?.cancel()
        job = viewModelScope.launch {
            try {
                val info = withContext(Dispatchers.IO) { host.probe(uri) }
                showFrame(uri, info, timeSec, null)
            } catch (e: CancellationException) { throw e } catch (e: Exception) { logError(TAG, "debugSelect mislukt", e) }
        }
    }

    /** Debug: romp-volgen uitzetten (alleen voor vergelijkingen met de situatie voor fase 2c). */
    var debugHullTracking = true

    /** Automatisch bootpunt (zie `analysis/AutoFoot.kt`): standaard aan (besluit coach, fase 3); alleen gebruikt als er geen getikt punt is. Debug: `--es debug_foot off` zet het uit. */
    var debugAutoFoot = true
    var debugHullStride = HullStep.Stride.Every

    private fun runAnalysis(uri: String, roi: Roi, startSec: Double, exportName: String?, footTap: Pt? = null) {
        params = params.withEventDefinition(settings.eventDefinition)
        job?.cancel()
        val startMs = elapsedMs()
        _state.value = GalleryState.Analysing(uri, 0, 1, startMs)
        job = viewModelScope.launch {
            val t0 = elapsedMs()
            try {
                val result = withContext(Dispatchers.Default) {
                    host.analyseRider(RiderRequest(uri, roi, startSec, useGpu, footTap, debugHullTracking, debugAutoFoot, debugHullStride, params, mode)) { done, total ->
                        // alleen bijwerken bij een zichtbare verandering, anders overspoelt het de UI
                        val cur = _state.value
                        if (cur is GalleryState.Analysing && (done == total || done % 5 == 0)) _state.value = GalleryState.Analysing(uri, done, total, startMs)
                    }
                }
                val ms = elapsedMs() - t0
                logInfo(TAG, "ANALYSIS_DONE frames=${result.frames.size} strokes=${result.strokeList.size} ms=$ms extractMs=${result.raw.elapsedMs} coreMs=${result.coreMs}")
                if (exportName != null) {
                    withContext(Dispatchers.IO) { host.debugExport(result, exportName, ms) }
                    logInfo(TAG, "EXPORT_DONE $exportName")
                }
                _state.value = GalleryState.Done(uri, result)
                saveSession(uri, result, startSec)
                if (debugExportVideo) startExport(ExportOptions(trail = debugTrail))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logError(TAG, "analyse mislukt", e)
                _state.value = GalleryState.Failed(Res.string.gallery_analysis_failed, e.message)
            }
        }
    }

    /** Id van de sessie waarin de laatste analyse is bewaard (null zolang dat loopt of als het bewaren mislukte). */
    var savedSessionId by mutableStateOf<Long?>(null)
        private set

    /** Bewaart de analyse als sessie (Room + ruw bestand) zonder het tonen van het resultaat op te houden. */
    private fun saveSession(uri: String, result: AnalysisResult, startSec: Double) {
        savedSessionId = null
        viewModelScope.launch {
            try {
                val sessionSettings = SessionSettings(params.strokes.method, mode, if (useGpu) "GPU" else "CPU", debugHullTracking, params.strokes.eventDefinition)
                val thumb = withContext(Dispatchers.IO) { host.thumbnail(uri, startSec) }
                val id = store.save(result, uri, SOURCE_GALLERY, sessionSettings, thumb, riderHeightCm = settings.defaultHeightOrNull())
                savedSessionId = id
                logInfo(TAG, "SESSION_SAVED id=$id strokes=${result.strokeList.size}")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                logError(TAG, "sessie bewaren mislukt", e)
            }
        }
    }

    companion object {
        const val TAG = "RoeiCoach"
        /** Bron van een sessie uit de galerij (zelfde waarde als `SessionRecorder.SOURCE_GALLERY`). */
        const val SOURCE_GALLERY = "gallery"
    }
}
