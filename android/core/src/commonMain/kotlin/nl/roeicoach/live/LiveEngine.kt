package nl.roeicoach.live

import nl.roeicoach.analysis.DetectMode
import nl.roeicoach.analysis.FrameCropper
import nl.roeicoach.analysis.PersonFollower
import nl.roeicoach.analysis.PoseDetector
import nl.roeicoach.analysis.PoseDetectorFactory
import nl.roeicoach.analysis.PoseModel
import nl.roeicoach.analysis.PoseUse
import nl.roeicoach.analysis.RiderExtractor
import nl.roeicoach.core.AnalysisMode
import nl.roeicoach.core.DEFAULT_PARAMS
import nl.roeicoach.core.EventDefinition
import nl.roeicoach.core.LiveRatio
import nl.roeicoach.core.MonoClock
import nl.roeicoach.core.PersonRoi
import nl.roeicoach.core.Pt
import nl.roeicoach.core.RawFrame
import nl.roeicoach.core.Roi
import nl.roeicoach.core.Stroke
import nl.roeicoach.core.VideoSize
import nl.roeicoach.core.analyse
import nl.roeicoach.core.paramsForMode
import nl.roeicoach.core.torsoMeasure
import nl.roeicoach.core.withEventDefinition
import nl.roeicoach.video.AutoSelector
import nl.roeicoach.video.RoiSelection
import nl.roeicoach.video.VideoInfo
import kotlin.concurrent.Volatile
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToLong

/**
 * The live analysis (since 0.8.0 the simple Live mode): frames (YUV) in, per frame the pose of the chosen rower and from that tempo and the stroke : recovery ratio out.
 * The same stroke detection as the gallery (`detectStrokes` with robust SPM), but causal and over the last [LiveParams.WINDOW_SEC] seconds. No skeleton, no hull or
 * foot-point follower, no leg model and no full assessment any more: the extended analysis follows afterwards on the saved video (heavy model).
 *
 *  - pose thread: crop of the follow camera and MediaPipe (`PersonFollower`, full model at [LiveParams.FPS_FULL] fps);
 *  - snapshot thread (low priority): stroke detection and tempo every [LiveParams.FAST_INTERVAL_MS] (cheap, a few ms).
 *
 * Backpressure: between source and pose thread a single slot holding only the latest frame (older ones are replaced). The camera source only delivers a frame
 * if there is a free buffer.
 *
 * Common code since phase 9c-4 (before: `:app`): clock, threads and locks come from the [LiveRuntime], the pose detectors from the [PoseDetectorFactory]
 * (Android: MediaPipe, iOS: the Swift bridge), the definition of catch and finish from `eventDefinition` (read at every snapshot, as the setting could change).
 */
@OptIn(ExperimentalAtomicApi::class)
class LiveEngine(
    private val rt: LiveRuntime,
    private val detectors: PoseDetectorFactory,
    private val eventDefinition: () -> EventDefinition,
    private val onView: (LiveView) -> Unit,
    private val onEvent: (LiveEvent) -> Unit,
    /** Whether the follower's main pose detector tries the GPU (falls back to the CPU); Android Live always uses the CPU, iOS follows the setting. */
    private val preferGpu: () -> Boolean = { false },
) {
    val stats = LiveStats()
    val pool = FramePool(rt.newLock(), 5)
    val governor = AnalysisGovernor()
    private val params = DEFAULT_PARAMS
    private val lock = rt.newLock()

    @Volatile private var running = false
    private val slot = AtomicReference<PooledFrame?>(null)
    private val signal = rt.newSignal()
    private var threads = ArrayList<LiveThread>()

    private class Tap(val roiCenter: Pt)

    // ---- requests from outside ----
    private val pendingTap = AtomicReference<Tap?>(null)
    @Volatile private var restartRequested = false
    @Volatile var tracking = false; private set
    /** Desired analysis fps: the source drops the rest. */
    val targetFps: Double get() = governor.fps
    /** The source must deliver frames now (a rower has been chosen or a tap is pending). */
    val wantsFrames: Boolean get() = running && (tracking || pendingTap.load() != null || (autoSelect && autoDue()))

    // ---- automatic rower choice (only the Ergometer mode turns `autoSelect` on; Live keeps tapping) ----
    /** Ergometer mode: as long as nobody is chosen, search for persons on the whole frame about 3x per second and choose as soon as [AutoSelector] has a stable winner. Tapping still takes precedence. */
    @Volatile var autoSelect = false
    /** Times of the ergometer strokes in analysis time (s), for choosing between several persons; null = not known. */
    @Volatile var autoStrokeTimes: (() -> List<Double>)? = null
    @Volatile var autoStatus: AutoSelector.Status = AutoSelector.Status.NoPerson; private set
    /** Persons found (centre of the hull, normalised) in the last search round, to display. */
    @Volatile var autoCandidates: List<Pt> = emptyList(); private set
    private val selector = AutoSelector()
    private var autoPose: PoseDetector? = null
    private var autoCropper: FrameCropper? = null
    @Volatile private var lastAutoMs = 0L
    @Volatile private var autoHoldUntilMs = 0L

    private fun autoDue(): Boolean = lock.withLock {
        val now = rt.elapsedMs()
        if (now < autoHoldUntilMs || now - lastAutoMs < 330) false else { lastAutoMs = now; true }
    }

    // ---- state of the pipeline ----
    private var follower: PersonFollower? = null
    private var dispW = 0; private var dispH = 0; private var rotation = 0
    private var lastTsMs = -1L
    private var windowRaw = ArrayList<RawFrame>()
    var sizeGuard = SizeGuard(); private set
    @Volatile var sizeMedianPx = 0.0; private set
    /** Delegate and decoder info for the analysis info. */
    @Volatile var delegateUsed = "CPU"; private set
    @Volatile var videoInfo: VideoInfo? = null; private set

    // ---- outcome of the stroke detection ----
    @Volatile private var spm: Double? = null
    @Volatile private var ratio: Double? = null
    @Volatile private var strokeCount = 0
    /** All session strokes so far (catch, finish, next, spm), deduplicated on catch time; for the sidecar file and the comparison with the gallery. Read them with [sessionStrokesSnapshot]. */
    private val sessionStrokes = ArrayList<Stroke>()
    private val strokesLock = rt.newLock()
    private var lastCatchEmitted = Double.NEGATIVE_INFINITY
    private var lastFinishEmitted = Double.NEGATIVE_INFINITY

    /** (time of the window end, SPM) at each change, for the comparison with the gallery (replay). */
    private val spmTrace = ArrayList<Pair<Double, Double>>()
    private val traceLock = rt.newLock()

    /** For the sidecar file: every processed frame (raw) goes there while recording. */
    @Volatile var frameSink: ((RawFrame) -> Unit)? = null

    fun sessionStrokesSnapshot(): List<Stroke> = strokesLock.withLock { sessionStrokes.toList() }
    fun spmTraceSnapshot(): List<Pair<Double, Double>> = traceLock.withLock { spmTrace.toList() }

    fun start() {
        if (running) return
        running = true
        stats.startedAtMs = rt.elapsedMs()
        threads = arrayListOf(
            rt.startThread("live-pose", LiveThreadKind.Pose, body = ::poseLoop),
            rt.startThread("live-snapshot", LiveThreadKind.Snapshot, body = ::snapshotLoop),
        )
    }

    fun stop() {
        running = false
        signal.release()
        threads.forEach { it.interrupt() }
        threads.forEach { runCatching { it.join(2000) } }
        threads.clear()
        slot.exchange(null)?.release()
        autoPose?.close(); autoPose = null; autoCropper?.release(); autoCropper = null; selector.reset(); autoCandidates = emptyList()
        resetPipeline("stop")
        tracking = false
        pendingTap.store(null)
        strokesLock.withLock { sessionStrokes.clear() }
    }

    /** The coach taps on the rower (normalised in the displayed frame). */
    fun selectRower(x: Double, y: Double) {
        pendingTap.store(Tap(Pt(x, y)))
    }

    /** Stops following (the coach wants to choose another rower). */
    fun clearSelection() {
        // with automatic choice: wait a few seconds, otherwise it immediately chooses the same person again
        autoHoldUntilMs = rt.elapsedMs() + 4000; selector.reset(); autoCandidates = emptyList()
        keepOnRestart = false
        restartRequested = true
        tracking = false
        pendingTap.store(null)
    }

    /** Zoom or rotation: frame displacement is no longer comparable. The follower starts over (the follow frame stays). */
    fun viewChanged(zoomFactorChange: Double = 1.0) { zoomFactor = zoomFactorChange; keepOnRestart = true; restartRequested = true }
    @Volatile private var zoomFactor = 1.0
    @Volatile private var keepOnRestart = true

    /** Offering a frame (by the source); a frame not yet processed is replaced. The source hands over its own reference. */
    fun offer(f: PooledFrame) {
        stats.framesIn++
        f.arrivedNs = rt.elapsedNs()
        val old = slot.exchange(f)
        if (old != null) { stats.framesDropped++; old.release() } else signal.release()
    }

    /** Like [offer], but waits until the pose thread has picked up the previous frame (replay parity: do not drop frames). */
    fun offerBlocking(f: PooledFrame) {
        while (running && slot.load() != null) rt.sleep(1)
        offer(f)
    }

    // ---------------------------------------------------------------- pose thread
    private fun poseLoop() {
        while (running) {
            if (!signal.acquire()) break
            if (!running) break
            pumpFrame()
        }
    }

    /** Takes the waiting frame (if any) and processes it. Internal so that a test can step the pose thread without threads. */
    internal fun pumpFrame() {
        val f = slot.exchange(null) ?: return
        try { processFrame(f) } catch (e: Throwable) {
            rt.logError("live: frame failed", e)
            f.release()
        }
    }

    private fun processFrame(f: PooledFrame) {
        val t0 = MonoClock.nanoTime()
        stats.queue.add((rt.elapsedNs() - f.arrivedNs) / 1e6)
        if (restartRequested) {
            restartRequested = false
            // zoom or rotation: pick up the same rower again (the centre of the follow frame, shifted along with zoom), with a new follower
            val c = if (keepOnRestart) follower?.currentRoi?.let { Pt(it.x + it.w / 2, it.y + it.h / 2) } else null
            val z = zoomFactor; zoomFactor = 1.0
            resetPipeline(if (z != 1.0) "zoom" else "herstart")
            if (c != null) pendingTap.compareAndSet(null, Tap(Pt((0.5 + (c.x - 0.5) * z).coerceIn(0.02, 0.98), (0.5 + (c.y - 0.5) * z).coerceIn(0.02, 0.98))))
        }
        val dw = if (f.rotation == 90 || f.rotation == 270) f.height else f.width
        val dh = if (f.rotation == 90 || f.rotation == 270) f.width else f.height
        if (dw != dispW || dh != dispH || f.rotation != rotation) {
            val had = follower != null
            dispW = dw; dispH = dh; rotation = f.rotation
            videoInfo = VideoInfo(dw, dh, f.rotation, 0.0, "video/avc", 30.0)
            if (had) {
                // a different orientation: the tap and all positions belong to the old frame
                resetPipeline("beeldrichting/resolutie ${dispW}x${dispH} rot $rotation"); tracking = false; onEvent(LiveEvent.ViewChanged)
                f.release(); return
            }
        }
        val tap = pendingTap.exchange(null)
        if (tap != null) { keepOnRestart = true; beginTracking(tap) }
        val fol = follower
        if (fol == null) {
            if (autoSelect && tap == null) try { runAutoSelect(f) } catch (e: Throwable) { rt.logWarn("live: automatic rower choice failed", e) }
            f.release(); return
        }
        val ts = max(lastTsMs + 1, (f.timeSec * 1000).roundToLong())
        lastTsMs = ts
        val step = fol.process(f.yuv(), f.timeSec, ts)
        if (step.stopped) {
            f.release()
            tracking = false
            follower?.close(); follower = null
            onEvent(LiveEvent.Lost)
            return
        }
        stats.cropMs = stats.mix(stats.cropMs, step.cropMs, stats.framesDone)
        stats.poseMs = stats.mix(stats.poseMs, step.poseMs, stats.framesDone)
        val ms = (MonoClock.nanoTime() - t0) / 1e6
        stats.poseThreadMs = stats.mix(stats.poseThreadMs, ms, stats.framesDone)
        stats.cropYuv.add(step.cropYuvMs); stats.cropBitmap.add(step.cropBitmapMs); stats.mpImage.add(step.mpImageMs); stats.detect.add(step.detectMs)
        stats.convert.add(step.convertMs); stats.rest.add(step.restMs); stats.redetect.add(step.redetectMs); stats.poseThread.add(ms)
        stats.roiSrcPx.add(step.cropSourcePx.toDouble())
        if (step.generalPath) stats.generalPathFrames++
        if (step.lost) stats.lostFrames++
        finishFrame(f, step, ms)
    }

    /** Searches for persons on the whole frame and lets the selector decide; with a winner the ordinary tap route follows ([beginTracking] at the next frame). */
    private fun runAutoSelect(f: PooledFrame) {
        val pose = autoPose ?: detectors.create(PoseModel.forUse(PoseUse.FindPersons), DetectMode.IMAGE, 5, false).also { autoPose = it }
        val cr = autoCropper ?: FrameCropper().also { autoCropper = it }
        val bmp = cr.crop(f.yuv(), Roi(0.0, 0.0, 1.0, 1.0), rotation, dispW.toDouble(), dispH.toDouble(), 640.0, true)
        val persons = pose.detect(bmp, 0)
        val cands = persons.mapNotNull { p ->
            val m = torsoMeasure(p, 0.4, dispW.toDouble(), dispH.toDouble()) ?: return@mapNotNull null
            val vis = intArrayOf(11, 12, 23, 24).toList().mapNotNull { p.getOrNull(it)?.v }.let { if (it.isEmpty()) 0.0 else it.average() }
            AutoSelector.Candidate(m.x, m.y, m.torsoPx / dispH, vis)
        }
        autoCandidates = cands.map { Pt(it.x, it.y) }
        val st = selector.update(f.timeSec, cands, autoStrokeTimes?.invoke() ?: emptyList())
        autoStatus = st
        if (st is AutoSelector.Status.Chosen) {
            selector.reset()
            pendingTap.store(Tap(Pt(st.x, st.y)))
            onEvent(LiveEvent.AutoSelected(st.x, st.y))
        }
    }

    private fun beginTracking(tap: Tap) {
        resetPipeline("tik")
        val roi = RoiSelection.initialRoiAt(tap.roiCenter.x, tap.roiCenter.y, dispW, dispH)
        follower = PersonFollower(detectors, dispW.toDouble(), dispH.toDouble(), rotation, RiderExtractor.FPS, roi, preferGpu = preferGpu(), model = PoseModel.forUse(PoseUse.Live), fastDownscale = true)
        delegateUsed = follower!!.delegateUsed
        tracking = true
        onEvent(LiveEvent.Started)
    }

    /** Number of restarts of the pipeline (the analysis window is then cleared) and the reason for the last one; for the Analyse-info. */
    @Volatile var resets = 0; private set
    @Volatile var lastResetReason = "-"; private set

    /** Clears the frame history and the follower (after zoom/rotation or a new tap); the window starts over. */
    private fun resetPipeline(reason: String = "?") {
        resets++; lastResetReason = reason
        lock.withLock {
            windowRaw = ArrayList()
            spm = null; ratio = null
            lastCatchEmitted = Double.NEGATIVE_INFINITY; lastFinishEmitted = Double.NEGATIVE_INFINITY
        }
        follower?.close(); follower = null
        sizeGuard.reset()
        lastTsMs = -1
    }

    /** The frame has been processed: the pose goes into the window and to the sidecar, then the notifications. (No hull or boat-point step any more.) */
    private fun finishFrame(f: PooledFrame, step: PersonFollower.Step, poseThreadMs: Double) {
        f.release()
        val raw = RawFrame(stats.framesDone.toInt(), f.timeSec, listOfNotNull(step.chosen), listOf(PersonRoi(0, step.usedRoi)))
        lock.withLock {
            windowRaw.add(raw)
            val cutoff = f.timeSec - LiveParams.WINDOW_SEC - 1.0
            var drop = 0
            while (drop < windowRaw.size - 1 && windowRaw[drop].timeSec < cutoff) drop++
            if (drop > 0) windowRaw.subList(0, drop).clear()
        }
        frameSink?.invoke(raw)
        stats.latencyMs = stats.mix(stats.latencyMs, (rt.elapsedNs() - f.arrivedNs) / 1e6, stats.framesDone)
        stats.framesDone++
        if (governor.add(poseThreadMs, f.timeSec)) stats.fpsSwitches++
        step.chosen?.let { p -> torsoMeasure(p, 0.4, dispW.toDouble(), dispH.toDouble())?.let { sizeGuard.add(it.torsoPx) } }
        sizeMedianPx = sizeGuard.medianPx
        publish(f.timeSec, step.chosen != null, step.roi)
    }

    private fun publish(timeSec: Double, hasPerson: Boolean, roi: Roi?) {
        onView(
            LiveView(
                timeSec, hasPerson, roi, sizeGuard.medianPx, sizeGuard.level, spm, strokeCount, ratio,
                governor.fps, governor.avgMs, lost = !hasPerson && (follower?.missCount ?: 0) >= 10,
            ),
        )
    }

    // ---------------------------------------------------------------- snapshot thread
    private fun snapshotLoop() {
        while (running) {
            if (!rt.sleep(LiveParams.FAST_INTERVAL_MS)) break
            snapshot()
        }
    }

    /** One round of stroke detection over the window. Internal so that a test can step the snapshot thread without threads. */
    internal fun snapshot() {
        val frames: List<RawFrame> = lock.withLock { ArrayList(windowRaw) }
        if (!tracking || frames.size < 30) return
        val endT = frames.last().timeSec
        val startT = endT - LiveParams.WINDOW_SEC
        val win = frames.filter { it.timeSec >= startT }
        try {
            val t0 = MonoClock.nanoTime()
            // catch/finish: the (experimental) setting determines where catch and finish lie; the hand extremes are the default
            val def = eventDefinition()
            val a = analyse(win, VideoSize(dispW.toDouble(), dispH.toDouble()), paramsForMode(AnalysisMode.Live, params.withEventDefinition(def)).analysis)
            stats.fastMs = stats.mix(stats.fastMs, (MonoClock.nanoTime() - t0) / 1e6, stats.framesDone / 10)
            acceptStrokes(a.derived.strokes.strokes, startT, endT, a.derived.strokes.catches.map { it.timeSec }, a.derived.strokes.finishes.map { it.timeSec })
        } catch (e: Throwable) {
            rt.logError("live: stroke detection failed", e)
        }
    }

    /**
     * Takes strokes from a snapshot into the session: only strokes that are not at the edge of the window (where the stroke detection is
     * incomplete) and not yet known (deduplicated on catch time). Reports new catches and finishes for the flash.
     */
    private fun acceptStrokes(strokes: List<Stroke>, startT: Double, endT: Double, catches: List<Double>, finishes: List<Double>) {
        catches.maxOrNull()?.let { if (it > lastCatchEmitted + 0.3) { lastCatchEmitted = it; onEvent(LiveEvent.Catch(it)) } }
        finishes.maxOrNull()?.let { if (it > lastFinishEmitted + 0.3) { lastFinishEmitted = it; onEvent(LiveEvent.Finish(it)) } }
        strokesLock.withLock {
            for (s in strokes) {
                if (s.catchTimeSec < startT + 1.5 && startT > 0.5) continue
                if (s.nextCatchTimeSec > endT - 0.3) continue
                val k = sessionStrokes.indexOfFirst { abs(it.catchTimeSec - s.catchTimeSec) < 0.6 }
                if (k >= 0) sessionStrokes[k] = s // the newest result counts (more context)
                else sessionStrokes.add(s)
            }
            sessionStrokes.sortBy { it.catchTimeSec }
            strokeCount = sessionStrokes.size
            val newSpm = sessionStrokes.lastOrNull()?.rollingSpmRobust
            if (newSpm != null && newSpm != spm) traceLock.withLock { spmTrace.add(endT to newSpm) }
            spm = newSpm
            ratio = LiveRatio.recoveryPerDrive(sessionStrokes)
        }
    }
}
