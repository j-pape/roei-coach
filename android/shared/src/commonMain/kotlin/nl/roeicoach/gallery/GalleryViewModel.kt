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

/** A drone outcome, opaque to the shared code: the drone mode stays in :app (not in the first iOS version). `DroneOutcome` implements this. */
interface DroneHandle

/**
 * The player of a video, decoupled from Media3. Android: `ExoVideoPlayer` (ExoPlayer, in :app). iOS: `IosVideoPlayer` (AVPlayer). Without a real player (the fake data without a video file) [ClockVideoPlayer] runs
 * its own clock, so the overlay, scrubbing and looping work on a plain background.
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

/** Player without picture with its own clock (see [VideoPlayer]). Starts paused at 0. */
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

/** An exported analysis video: where it is and how large it is. */
class ExportedVideo(val path: String, val sizeBytes: Long)

/** Everything the analysis of one rower needs (the shared code knows neither MediaPipe nor decoding). */
class RiderRequest(
    val uri: String, val roi: Roi, val startSec: Double, val preferGpu: Boolean, val footTap: Pt?, val hullTracking: Boolean, val autoFoot: Boolean,
    val hullStride: HullStep.Stride, val params: AnalysisParams, val mode: AnalysisMode,
)

/**
 * What the platform provides for the gallery (phase 9b-6). Android: the existing code (ExoPlayer, MediaPipe, MediaCodec, MediaStore, FileProvider) in `AndroidGalleryHost` (:app).
 * iOS: nothing real for now; picking a video comes in 9c-1, analysing in 9c-2, PDF and sharing in 9c-3 (`IosGalleryHost`: the analysis commands report "niet beschikbaar").
 */
interface GalleryHost {
    /** Only in debuggable builds: shows the analysis info expanded by default and enables the debug entry points. */
    val isDebuggable: Boolean

    /** Text with the technical data of an analysis (for "kopieer analyse-info"). */
    fun analysisInfo(result: AnalysisResult): String

    /** Can videos be analysed (decoding and MediaPipe)? */
    val canAnalyse: Boolean

    /** Is the drone mode (top view) available? Not in the first iOS version. */
    val supportsDrone: Boolean

    /** Can the analysis video (MP4 with overlay) be exported? Not in the first iOS version. */
    val canExport: Boolean

    /** The name to show for a chosen video (iOS: the original name, since the copy is named after a UUID); null: the screen's own title. */
    fun videoName(uri: String): String? = null

    /** A player for the video; `durationSec` is the duration according to the analysis (for players without a real picture). `muted` for the inset player. */
    fun createPlayer(uri: String, durationSec: Double, muted: Boolean): VideoPlayer

    // ---- picking a video and the preview frame ----
    suspend fun probe(uri: String): VideoInfo
    suspend fun previewFrame(uri: String, timeSec: Double): ImageBitmap
    suspend fun autoDecide(preview: ImageBitmap, info: VideoInfo): AutoPick.Decision

    /** Finds up to `max` people in the frame (for the seat proposal of a crew). */
    suspend fun findPoses(preview: ImageBitmap, max: Int): List<nl.roeicoach.core.Pose>

    // ---- analysing ----
    suspend fun analyseRider(req: RiderRequest, onProgress: (done: Int, total: Int) -> Unit): AnalysisResult
    suspend fun analyseCrew(uri: String, seeds: List<Roi>, startSec: Double, preferGpu: Boolean, params: AnalysisParams, mode: AnalysisMode, oar: List<nl.roeicoach.core.OarSide>, heightCm: Int?, onProgress: (done: Int, total: Int) -> Unit): Pair<CrewRaw, CrewResult>
    suspend fun analyseDrone(uri: String, info: VideoInfo, startSec: Double, tap: Pt, onProgress: (done: Int, total: Int) -> Unit): DroneHandle

    /** Only for the debug entry point (adb): writes the result to JSON. */
    suspend fun debugExport(result: AnalysisResult, exportName: String, elapsedMs: Long) {}

    /** Only for the debug entry point (adb): crew analysis without a screen. */
    suspend fun debugCrew(uri: String, seeds: List<Roi>, startSec: Double, name: String, offline: Boolean, oar: List<nl.roeicoach.core.OarSide>) {}

    // ---- saving ----
    /** A JPEG thumbnail of the frame at `startSec` (and remembers the read permission for the video); null if that fails. */
    suspend fun thumbnail(uri: String, startSec: Double): ByteArray?
    suspend fun saveDrone(store: SessionStore, handle: DroneHandle, uri: String, startSec: Double): Long

    // ---- sharing and exporting ----
    /** Creates the PDF report of a crew session and opens the share menu; throws an error if it fails. */
    suspend fun shareCrewReport(store: SessionStore, sessionId: Long, boatType: String, crew: CrewResult, highlight: Int?, references: List<nl.roeicoach.analysis.CrewReference>)
    suspend fun shareDroneReport(handle: DroneHandle)
    suspend fun exportVideo(uri: String, result: AnalysisResult, opts: ExportOptions, onProgress: (done: Int, total: Int) -> Unit): ExportedVideo
}

/** State of the MP4 export (lives in the ViewModel, so also after the screen rotates). */
sealed interface ExportState {
    data object Idle : ExportState
    class Running(val done: Int, val total: Int, val startMs: Long) : ExportState
    class Done(val path: String, val sizeBytes: Long, val elapsedMs: Long, val shared: Boolean = false) : ExportState
    class Failed(val detail: String?) : ExportState
}

sealed interface GalleryState {
    data object Idle : GalleryState

    /** First frame shown; the coach taps the rower. `roi` = the start frame (chosen automatically or by a tap). */
    class Selecting(
        val uri: String,
        val preview: ImageBitmap,
        val video: VideoInfo,
        /** Time of the shown frame; the analysis starts here (the box belongs to this frame). */
        val timeSec: Double,
        val roi: Roi?,
        val roiIsAuto: Boolean,
        val autoBusy: Boolean,
        /** The app does not dare to choose (multiple people, too small, nothing found): a tap is required. */
        val needsTap: AutoPick.NeedsTapReason?,
        /** Optional tapped boat point (foot stretcher or bow of this rower), normalised in the shown frame; null = skipped. */
        val footTap: Pt? = null,
        /** A tap now designates the foot stretcher instead of the rower. */
        val footMode: Boolean = false,
    ) : GalleryState

    /** Only if a platform cannot analyse (fallback; since 9c-2 iOS can): the chosen video is shown without analysis, with a notice. */
    class Viewing(val uri: String, val video: VideoInfo, val name: String? = null) : GalleryState

    class Analysing(val uri: String, val done: Int, val total: Int, val startMs: Long = 0L) : GalleryState

    class Done(val uri: String, val result: AnalysisResult) : GalleryState

    /** Crew analysis done (phase 5a): the outcome per seat; `sessionId` = the saved crew session (null while that is in progress). */
    class CrewDone(val uri: String, val crew: CrewResult, val sessionId: Long? = null, val boatType: String = "") : GalleryState

    /** Drone analysis done (top view, experimental); `sessionId` = the saved session (null while that is in progress or if saving failed). */
    class DroneDone(val uri: String, val outcome: DroneHandle, val sessionId: Long? = null) : GalleryState

    /** `messageRes` is a text from strings.xml; `detail` is the technical reason. */
    class Failed(val messageRes: org.jetbrains.compose.resources.StringResource, val detail: String?) : GalleryState
}

/** Viewing angle of the recording: side view (default) or top view (drone, experimental; single scull only). */
enum class ViewMode { Side, Top }

/** A seat marker on the first frame: normalised centre of the trunk and whether a detection lies on it (otherwise an expected spot). */
class SeatMark(val x: Double, val y: Double, val found: Boolean)

/**
 * Seat choice for a crew: boat type, the markers (0 = stroke), the selected seat and whether the next tap adds a seat. `oar` = the side of the oar per
 * seat for sweep rowing (alternating by default, the stroke seat on port); `direction` = direction of the feet in the frame (+1 = right) once known, for the explanation of which side
 * of the boat faces the camera.
 */
data class CrewPick(
    val spec: nl.roeicoach.core.BoatSpec, val seats: List<SeatMark>, val selected: Int? = null, val add: Boolean = false, val busy: Boolean = false,
    val oar: List<nl.roeicoach.core.OarSide> = nl.roeicoach.core.defaultOarSides(spec.seats), val direction: Int? = null,
) {
    /** Side of the oar per seat, always `None` for a sculling boat. */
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

    /** The player lives here, so it survives the screen rotating (position and play/pause are preserved). */
    fun playerFor(uri: String, durationSec: Double = 0.0): VideoPlayer {
        player?.let { if (playerUri == uri) return it }
        releasePlayer()
        val p = host.createPlayer(uri, durationSec, false)
        player = p
        playerUri = uri
        return p
    }

    /** Second player (without sound) for the tracking-camera inset; the playback screen keeps it in sync with the main player. */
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

    /** Exports the analysis video to an MP4 in the cache; progress and cancelling via [exportState] and [cancelExport]. */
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
                logError(TAG, "export failed", e)
                _export.value = ExportState.Failed(e.message)
            }
        }
    }

    fun cancelExport() { exportJob?.cancel(); _export.value = ExportState.Idle }
    fun dismissExport() { if (_export.value !is ExportState.Running) _export.value = ExportState.Idle }
    fun markShared() { (_export.value as? ExportState.Done)?.let { _export.value = ExportState.Done(it.path, it.sizeBytes, it.elapsedMs, true) } }

    override fun onCleared() = releasePlayer()

    /** Is the gallery mode open (preserved when the screen rotates). */
    var galleryOpen by mutableStateOf(false)

    /** Parameters of the analysis; switchable in debug (hand/cycle) for the comparison with the lab. */
    private var params: AnalysisParams = DEFAULT_PARAMS

    /** Pose delegate: try GPU (with automatic fallback to CPU). CPU by default: the GPU delegate computes in float16 and can change the landmarks slightly. */
    var useGpu by mutableStateOf(settings.useGpu)
    /** LIVE (causal) by default: the offline mode (hip average with inward-shifted edge windows) is available but showed no clear advantage in the measurements. */
    private var mode: AnalysisMode = AnalysisMode.Live

    /** Stroke on which the playback screen starts with "haal herhalen" on (from a saved session); -1 = just start. Read once by the screen. */
    var initialLoopStroke = -1

    /** Video time (s) to which the player jumps on opening and then pauses ("toon moment" for an erg finding); negative = nothing. */
    var initialSeekSec = -1.0

    /** Stores the manual erg synchronisation slider of a session (set by the session list on playback; null = store nothing). */
    var ergManualSaver: ((Long, Double) -> Unit)? = null
    fun saveErgManual(sessionId: Long, ms: Double) { ergManualSaver?.invoke(sessionId, ms) }

    /** Shows an already known result (e.g. a reopened session) in the playback screen, optionally on a stroke with looping on. */
    fun showResult(uri: String, result: AnalysisResult, loopStroke: Int = -1) {
        releasePlayer()
        job?.cancel()
        initialLoopStroke = loopStroke
        _state.value = GalleryState.Done(uri, result)
    }

    // ---- viewing angle: side view or top view (drone, experimental) ----
    var viewMode by mutableStateOf(ViewMode.Side)
        private set
    /** Boat type in the top view: only the single scull (1x) is analysed; a crew boat shows the crew text. */
    var topBoat by mutableStateOf(nl.roeicoach.core.BoatSpec.Single)
        private set
    /** Tap of the coach on the boat in the top view (normalised in the shown frame). */
    var droneTap by mutableStateOf<Pt?>(null)
        private set

    /** Chooses the viewing angle; on the selection screen the frame is shown again (without rower detection in top view: pose recognition does not work from above). */
    fun setView(m: ViewMode) {
        if (m == viewMode) return
        viewMode = m; crewPick = null; wide = null; topBoat = nl.roeicoach.core.BoatSpec.Single; droneTap = null
        val s = _state.value as? GalleryState.Selecting ?: return
        job?.cancel()
        job = viewModelScope.launch { try { showFrame(s.uri, s.video, s.timeSec, null) } catch (e: CancellationException) { throw e } catch (e: Exception) { logError(TAG, "loading frame failed", e) } }
    }

    fun reset() {
        viewMode = ViewMode.Side; topBoat = nl.roeicoach.core.BoatSpec.Single; droneTap = null
        crewPick = null; wide = null
        exportJob?.cancel(); _export.value = ExportState.Idle
        releasePlayer()
        job?.cancel()
        _state.value = GalleryState.Idle
    }

    /** Video chosen in the photo picker: load the first frame and propose a rower. */
    fun onVideoPicked(uri: String) {
        releasePlayer()
        job?.cancel()
        job = viewModelScope.launch {
            try {
                val info = withContext(Dispatchers.IO) { host.probe(uri) }
                if (!host.canAnalyse) {
                    // no analysis on this platform (fallback; iOS can analyse since 9c-2): the video can still be viewed
                    _state.value = GalleryState.Viewing(uri, info, host.videoName(uri))
                    return@launch
                }
                showFrame(uri, info, minOf(1.0, info.durationSec / 2), null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logError(TAG, "opening video failed", e)
                _state.value = GalleryState.Failed(Res.string.gallery_open_failed, e.message)
            }
        }
    }

    /** Other frame as preview (slider): the coach looks for a frame in which the rower is clearly visible. The tapped choice is dropped. */
    fun onSeekPreview(timeSec: Double) {
        val s = _state.value as? GalleryState.Selecting ?: return
        crewPick = null
        job?.cancel()
        job = viewModelScope.launch {
            try { showFrame(s.uri, s.video, timeSec, null) } catch (e: CancellationException) { throw e } catch (e: Exception) {
                logError(TAG, "loading frame failed", e)
            }
        }
    }

    /** Same video again: choose another rower. */
    fun reselect(uri: String, video: VideoInfo) {
        releasePlayer()
        job?.cancel()
        job = viewModelScope.launch { try { showFrame(uri, video, minOf(1.0, video.durationSec / 2), null) } catch (e: CancellationException) { throw e } catch (e: Exception) { _state.value = GalleryState.Failed(Res.string.gallery_open_failed, e.message) } }
    }

    private suspend fun showFrame(uri: String, info: VideoInfo, timeSec: Double, tapped: Roi?) {
        val bitmap = withContext(Dispatchers.IO) { host.previewFrame(uri, timeSec) }
        if (viewMode == ViewMode.Top) {
            // top view: no rower detection; the coach taps the boat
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

    // ---- crew choice (phase 5a) ----
    var crewPick by mutableStateOf<CrewPick?>(null)
        private set
    private var wide: Pair<Double, List<nl.roeicoach.core.Pose>>? = null

    /** Choose boat type: 1x = one rower (regular mode), otherwise a crew with a seat proposal starting from the stroke seat (sculling 2x/4x or sweep rowing 2-/4-/4+/8+). */
    fun setBoat(spec: nl.roeicoach.core.BoatSpec) {
        if (viewMode == ViewMode.Top) { topBoat = spec; crewPick = null; return }
        if (spec.seats <= 1) { crewPick = null; return }
        val s = _state.value as? GalleryState.Selecting
        val roi = s?.roi
        crewPick = CrewPick(spec, listOf(SeatMark(roi?.let { it.x + it.w / 2 } ?: 0.5, roi?.let { it.y + it.h / 2 } ?: 0.5, roi != null)), 0, false, roi != null)
        if (s != null && roi != null) proposeSeats(s, spec.seats, roi.x + roi.w / 2, roi.y + roi.h / 2)
    }

    /** Switches the side of the oar of a seat (port / starboard); only for sweep rowing. */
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
                } catch (e: Exception) { logWarn(TAG, "seat proposal failed", e); emptyList() }
            }
            // the chosen stroke seat: the detection closest to the tap; from it trunk length and direction (towards the feet)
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

    /** Direction of the feet in the frame (+1 = to the right) from knee and hip; the rowers face the stern, so the bow is on the other side. */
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

    /** Tap in crew mode: add, move the selected seat or (stroke seat) choose another stroke seat. Returns true if the tap was handled. */
    private fun onCrewTap(s: GalleryState.Selecting, c: CrewPick, u: Double, v: Double): Boolean {
        if (c.add) { crewPick = c.copy(seats = c.seats + SeatMark(u, v, true), oar = c.oarSides() + nl.roeicoach.core.defaultOarSides(c.seats.size + 1).last(), selected = c.seats.size, add = false, busy = false); return true }
        val k = c.selected
        if (k != null && k > 0) {
            crewPick = c.copy(seats = c.seats.mapIndexed { i, m -> if (i == k) SeatMark(u, v, true) else m }, selected = k, add = false, busy = false)
            return true
        }
        return false
    }

    /** The coach taps the rower (normalised frame coordinates). */
    fun onTap(u: Double, v: Double) {
        val s = _state.value as? GalleryState.Selecting ?: return
        if (viewMode == ViewMode.Top) {
            droneTap = Pt(u, v)
            _state.value = GalleryState.Selecting(s.uri, s.preview, s.video, s.timeSec, RoiSelection.initialRoiAt(u, v, s.video.width, s.video.height), roiIsAuto = false, autoBusy = false, needsTap = null)
            return
        }
        crewPick?.let { c -> if (onCrewTap(s, c, u, v)) return }
        if (s.footMode && s.roi != null) {
            // second tap: the foot stretcher of the chosen rower (stays in foot stretcher mode, so a tap can correct)
            _state.value = GalleryState.Selecting(s.uri, s.preview, s.video, s.timeSec, s.roi, s.roiIsAuto, false, null, Pt(u, v), true)
            return
        }
        // choosing another rower invalidates the foot stretcher
        val roi = RoiSelection.initialRoiAt(u, v, s.video.width, s.video.height)
        _state.value = GalleryState.Selecting(s.uri, s.preview, s.video, s.timeSec, roi, roiIsAuto = false, autoBusy = false, needsTap = null)
        crewPick?.let { c ->
            crewPick = c.copy(seats = listOf(SeatMark(u, v, true)), selected = 0, add = false, busy = true)
            (_state.value as? GalleryState.Selecting)?.let { proposeSeats(it, c.spec.seats, u, v) }
        }
    }

    /** Switches between "tap on the rower" and "tap on the rower's foot stretcher" (optional, may be skipped). */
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
        // without a choice (the app is unsure and the coach did not tap) no guess is made
        val roi = s.roi ?: return
        if (viewMode == ViewMode.Top) {
            val tap = droneTap ?: return
            if (topBoat.seats > 1) return // crews: not yet reliable in the top view (see DronePrecheck.CREW_TEXT)
            runDroneAnalysis(s.uri, s.video, s.timeSec, tap)
            return
        }
        val c = crewPick
        if (c != null && c.seats.size >= 2 && !c.busy) {
            // seat 0 = the tapped stroke seat (never an unconfirmed guess); the other markers were confirmed by the coach by pressing "Analyseer"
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

    /** Debug run from an intent (only in debuggable builds): fixed start box, optionally another method and export to JSON. */
    var debugExportVideo = false
    /** Debug: trail mode for the export (`--es debug_trail hand|back`). */
    var debugTrail = nl.roeicoach.core.TrailMode.Normal

    fun debugRun(uri: String, roi: Roi, startSec: Double, method: StrokeMethod?, exportName: String?, offline: Boolean = false, footTap: Pt? = null) {
        mode = if (offline) AnalysisMode.Offline else AnalysisMode.Live
        if (method != null) params = DEFAULT_PARAMS.copy(strokes = DEFAULT_PARAMS.strokes.copy(method = method))
        runAnalysis(uri, roi, startSec, exportName, footTap)
    }

    /** Debug (phase 5a): crew analysis without UI. */
    fun debugCrew(uri: String, seeds: List<Roi>, startSec: Double, name: String, offline: Boolean, oar: List<nl.roeicoach.core.OarSide> = emptyList()) {
        job?.cancel()
        job = viewModelScope.launch {
            try { host.debugCrew(uri, seeds, startSec, name, offline, oar) } catch (e: CancellationException) { throw e } catch (e: Throwable) { logError(TAG, "crew analysis failed", e) }
        }
    }

    /** Crew analysis (phase 5a): track per seat, compute the outcome per seat and save it as a crew session. */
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
                } catch (e: CancellationException) { throw e } catch (e: Throwable) { logError(TAG, "saving crew session failed", e) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logError(TAG, "crew analysis failed", e)
                _state.value = GalleryState.Failed(Res.string.gallery_analysis_failed, e.message)
            }
        }
    }

    /** Creates the PDF report of the crew session (session of the stroke seat + crew section) and opens the share menu. */
    /** `references`: the chosen reference per group of the crew (index = group; missing = stroke seat of the group). */
    fun shareCrewReport(s: GalleryState.CrewDone, highlight: Int? = null, references: List<nl.roeicoach.analysis.CrewReference> = emptyList()) {
        val id = s.sessionId ?: return
        viewModelScope.launch {
            try {
                host.shareCrewReport(store, id, s.boatType, s.crew, highlight, references)
            } catch (e: CancellationException) { throw e } catch (e: Throwable) { logError(TAG, "crew report failed", e) }
        }
    }

    /** Busy recomputing a crew analysis after changing the oar side. */
    var crewRecomputing by mutableStateOf(false)
        private set

    /**
     * Sets the side of the oar (port or starboard) of a seat and recomputes only the core from the stored raw data (no re-analysis of the video).
     * The choice is stored with the session. Only for a saved crew session with sweep rowing.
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
            } catch (e: CancellationException) { throw e } catch (e: Throwable) { logError(TAG, "changing oar side failed", e) } finally { crewRecomputing = false }
        }
    }

    /** Shows a reopened crew session. */
    fun showCrew(uri: String, crew: CrewResult, sessionId: Long, boatType: String) {
        releasePlayer(); job?.cancel()
        _state.value = GalleryState.CrewDone(uri, crew, sessionId, boatType)
    }

    /** Drone analysis (top view, experimental): two passes over the video, precheck, save as a session and show. Progress runs via [GalleryState.Analysing]. */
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
                } catch (e: CancellationException) { throw e } catch (e: Throwable) { logError(TAG, "saving drone session failed", e) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                logError(TAG, "drone analysis failed", e)
                _state.value = GalleryState.Failed(Res.string.gallery_analysis_failed, e.message)
            }
        }
    }

    /** Shows a reopened drone session. */
    fun showDrone(uri: String, outcome: DroneHandle, sessionId: Long) {
        releasePlayer(); job?.cancel()
        viewMode = ViewMode.Top
        _state.value = GalleryState.DroneDone(uri, outcome, sessionId)
    }

    /** Creates the PDF report of the drone analysis and opens the share menu. */
    fun shareDroneReport(s: GalleryState.DroneDone) {
        viewModelScope.launch {
            try {
                host.shareDroneReport(s.outcome)
            } catch (e: CancellationException) { throw e } catch (e: Throwable) { logError(TAG, "drone report failed", e) }
        }
    }

    /** Debug: open the selection screen for a file without the photo picker (for testing the seat choice via adb). `top` = top view (drone), `timeSec` = start frame. */
    fun debugSelect(uri: String, top: Boolean = false, timeSec: Double = 1.0) {
        if (top) viewMode = ViewMode.Top
        job?.cancel()
        job = viewModelScope.launch {
            try {
                val info = withContext(Dispatchers.IO) { host.probe(uri) }
                showFrame(uri, info, timeSec, null)
            } catch (e: CancellationException) { throw e } catch (e: Exception) { logError(TAG, "debugSelect failed", e) }
        }
    }

    /** Debug: switch off hull tracking (only for comparisons with the situation before phase 2c). */
    var debugHullTracking = true

    /** Automatic boat point (see `analysis/AutoFoot.kt`): on by default (coach decision, phase 3); only used if there is no tapped point. Debug: `--es debug_foot off` switches it off. */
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
                        // only update on a visible change, otherwise it floods the UI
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
                logError(TAG, "analysis failed", e)
                _state.value = GalleryState.Failed(Res.string.gallery_analysis_failed, e.message)
            }
        }
    }

    /** Id of the session in which the last analysis was saved (null while that is in progress or if saving failed). */
    var savedSessionId by mutableStateOf<Long?>(null)
        private set

    /** Saves the analysis as a session (Room + raw file) without holding up the display of the result. */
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
                logError(TAG, "saving session failed", e)
            }
        }
    }

    companion object {
        const val TAG = "RoeiCoach"
        /** Source of a session from the gallery (same value as `SessionRecorder.SOURCE_GALLERY`). */
        const val SOURCE_GALLERY = "gallery"
    }
}
