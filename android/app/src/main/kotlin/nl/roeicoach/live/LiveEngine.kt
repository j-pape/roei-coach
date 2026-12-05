package nl.roeicoach.live

import android.content.Context
import android.os.SystemClock
import nl.roeicoach.analysis.AnalysisResult
import nl.roeicoach.analysis.AutoFoot
import nl.roeicoach.analysis.HullStep
import nl.roeicoach.analysis.PersonFollower
import nl.roeicoach.analysis.PoseRunner
import nl.roeicoach.video.AutoSelector
import nl.roeicoach.analysis.RawExtraction
import nl.roeicoach.analysis.Timing
import nl.roeicoach.analysis.VideoAnalyzer
import nl.roeicoach.core.AnalysisMode
import nl.roeicoach.core.BoatKind
import nl.roeicoach.core.BoatSample
import nl.roeicoach.core.Frame
import nl.roeicoach.core.LegModel
import nl.roeicoach.core.PersonRoi
import nl.roeicoach.core.Pt
import nl.roeicoach.core.RawFrame
import nl.roeicoach.core.Roi
import nl.roeicoach.core.Stroke
import nl.roeicoach.core.VideoSize
import nl.roeicoach.core.analyse
import nl.roeicoach.core.hintFromPose
import nl.roeicoach.core.paramsForMode
import nl.roeicoach.core.smoothFrames
import nl.roeicoach.video.RoiSelection
import nl.roeicoach.video.VideoInfo
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.max
import kotlin.math.roundToLong

/** Wat het scherm van de live-analyse nodig heeft voor één beeld. */
class LiveView(
    /** Resultaat van de laatste volledige momentopname, uitgebreid met de beelden daarna (skelet, been, krachtbron); null zolang er nog geen is. */
    val result: AnalysisResult?,
    val timeSec: Double,
    val hasPerson: Boolean,
    /** Volgkader (genormaliseerd), voor een stippellijn rond de roeier. */
    val roi: Roi?,
    val torsoPx: Double,
    val sizeLevel: SizeLevel,
    /** Voortschrijdende SPM (laatste haal), null = nog onbekend. */
    val spm: Double?,
    val strokeCount: Int,
    /** Index van de laatste complete haal met een krachtbron-profiel in `result.assessed`, of null. */
    val chartIndex: Int?,
    /** Bron van de bootreferentie van de laatste haal als weergavetekst-id: "hull", "tap", "tap-auto", "hipMean", of null. */
    val bootSource: String?,
    val analysisFps: Double,
    val avgMs: Double,
    /** De roeier is kwijt (tijdelijk). */
    val lost: Boolean,
)

sealed interface LiveEvent {
    class Catch(val timeSec: Double) : LiveEvent
    class Finish(val timeSec: Double) : LiveEvent
    /** Te lang kwijt: de analyse is gestopt; de coach moet opnieuw tikken. */
    data object Lost : LiveEvent
    data object Started : LiveEvent
    /** Het getoonde beeld draaide (andere beeldrichting of resolutie): coördinaten zijn niet meer vergelijkbaar, de coach moet opnieuw tikken. */
    data object ViewChanged : LiveEvent

    /** Ergometer-stand: de roeier is automatisch gekozen (genormaliseerd midden van de romp in het getoonde beeld). */
    class AutoSelected(val x: Double, val y: Double) : LiveEvent
}

/** Tijd per stap in ms (gemiddelde per beeld) en tellingen, voor de Analyse-info en de HUD. */
/** Gemiddelde (over alle beelden sinds de start) en voortschrijdend gemiddelde van één stap, in ms. */
class Acc {
    @Volatile var sum = 0.0; @Volatile var n = 0L; @Volatile var ema = 0.0
    private val vals = DoubleArray(4000)
    fun add(v: Double) { if (n < vals.size) vals[n.toInt()] = v; sum += v; n++; ema = if (n < 5) v else ema + 0.05 * (v - ema) }
    val avg: Double get() = if (n == 0L) 0.0 else sum / n
    /** Percentiel (0..1) over de eerste 4000 waarden; 0 zonder metingen. */
    fun pct(p: Double): Double { val k = minOf(n.toInt(), vals.size); if (k == 0) return 0.0; val a = vals.copyOf(k); a.sort(); return a[((k - 1) * p).toInt()] }
}

class LiveStats {
    /** Opgesplitste tijden per beeld (ms). `queue` = wachttijd van het beeld voor de poze-draad hem pakt; `hullPut` = de poze-draad wacht op de romp-draad. */
    val copy = Acc(); val queue = Acc(); val cropYuv = Acc(); val cropBitmap = Acc(); val mpImage = Acc(); val detect = Acc(); val convert = Acc()
    val rest = Acc(); val redetect = Acc(); val hullPut = Acc(); val poseThread = Acc(); val hullThread = Acc(); val roiSrcPx = Acc()
    @Volatile var generalPathFrames = 0L
    @Volatile var lostFrames = 0L
    @Volatile var framesIn = 0L        // door de bron aangeboden (na fps-filter)
    @Volatile var framesDropped = 0L   // aangeboden maar vervangen door een nieuwer beeld
    @Volatile var framesDone = 0L
    @Volatile var cropMs = 0.0; @Volatile var poseMs = 0.0; @Volatile var hullMs = 0.0; @Volatile var tapMs = 0.0
    @Volatile var fastMs = 0.0; @Volatile var fullMs = 0.0
    @Volatile var poseThreadMs = 0.0; @Volatile var hullThreadMs = 0.0
    @Volatile var latencyMs = 0.0
    /** Kopie van het camerabeeld naar onze buffers (camera-draad), ms per beeld. */
    @Volatile var copyMs = 0.0
    @Volatile var hullSkipped = 0L
    @Volatile var fullCount = 0
    @Volatile var fpsSwitches = 0
    @Volatile var startedAtMs = 0L
    private val ema = 0.05
    fun mix(old: Double, v: Double, n: Long) = if (n < 5) v else old + ema * (v - old)
}

/**
 * De live-analyse (fase 3): beelden (YUV) in, per beeld skelet en tempo uit. Dezelfde onderdelen als de galerij (`PersonFollower`, `HullStep`,
 * `AnalysisResult.compute` en de tekencode), maar causaal en in een pijplijn op drie draden:
 *
 *  - poze-draad: uitsnede van de volgcamera en MediaPipe (`PersonFollower`), het langzaamste stuk (~16 ms);
 *  - romp-draad: romp-volgen en bootpunt (`HullStep`) van beeld n, terwijl de poze-draad al aan beeld n+1 werkt (pipelining);
 *  - momentopname-draad (lage prioriteit): haaldetectie en tempo elke [LiveParams.FAST_INTERVAL_MS] (goedkoop) en de volledige beoordeling met
 *    beenmodel en krachtbron elke [LiveParams.FULL_INTERVAL_MS] of direct na een nieuwe haal, over de laatste [LiveParams.WINDOW_SEC] seconden.
 *
 * Backpressure: tussen bron en poze-draad een enkele plek met alleen het laatste beeld (oudere worden vervangen), tussen poze- en romp-draad
 * een wachtrij van 1 (de poze-draad wacht dan). De camera-bron levert alleen een beeld aan als er een vrije buffer is.
 */
class LiveEngine(private val context: Context, private val onView: (LiveView) -> Unit, private val onEvent: (LiveEvent) -> Unit) {
    val stats = LiveStats()
    val pool = FramePool(5)
    val governor = AnalysisGovernor()
    private val params = VideoAnalyzer.PARAMS
    private val lock = Any()

    @Volatile private var running = false
    private val slot = AtomicReference<PooledFrame?>(null)
    private val signal = Semaphore(0)
    private val hullQueue = ArrayBlockingQueue<HullJob>(1)
    private var threads = ArrayList<Thread>()

    private class HullJob(val frame: PooledFrame, val step: PersonFollower.Step, val poseThreadMs: Double, val hintTime: Double, val benchHint: nl.roeicoach.core.HullHint? = null)
    private class Tap(val roiCenter: Pt, val footNorm: Pt?)

    // ---- vraag van buiten ----
    private val pendingTap = AtomicReference<Tap?>(null)
    private val pendingSeed = AtomicReference<Pair<Pt, Double>?>(null) // (pixels van het getoonde beeld, tijd van dat beeld)
    @Volatile private var restartRequested = false
    @Volatile var tracking = false; private set
    /** Gewenste analyse-fps: de bron laat de rest vallen. */
    val targetFps: Double get() = governor.fps
    /** De bron moet nu beelden aanleveren (er is een roeier gekozen of een tik wacht). */
    val wantsFrames: Boolean get() = running && (tracking || pendingTap.get() != null || (autoSelect && autoDue()))

    // ---- automatische roeierkeuze (alleen de Ergometer-stand zet `autoSelect` aan; Live blijft tikken) ----
    /** Ergometer-stand: zolang er niemand gekozen is, zoek ca. 3x per seconde personen op het hele beeld en kies zodra [AutoSelector] een stabiele winnaar heeft. Tikken blijft voorgaan. */
    @Volatile var autoSelect = false
    /** Tijden van de halen van de ergometer in analysetijd (s), voor het kiezen tussen meerdere personen; null = niet bekend. */
    @Volatile var autoStrokeTimes: (() -> List<Double>)? = null
    @Volatile var autoStatus: AutoSelector.Status = AutoSelector.Status.NoPerson; private set
    /** Gevonden personen (midden van de romp, genormaliseerd) bij de laatste zoekronde, om te tonen. */
    @Volatile var autoCandidates: List<Pt> = emptyList(); private set
    private val selector = AutoSelector()
    private var autoPose: PoseRunner? = null
    private var autoCropper: nl.roeicoach.analysis.Cropper? = null
    @Volatile private var lastAutoMs = 0L
    @Volatile private var autoHoldUntilMs = 0L

    private fun autoDue(): Boolean = synchronized(lock) {
        val now = SystemClock.elapsedRealtime()
        if (now < autoHoldUntilMs || now - lastAutoMs < 330) false else { lastAutoMs = now; true }
    }

    // ---- toestand van de pijplijn (poze-/romp-draad) ----
    private var follower: PersonFollower? = null
    private var hullStep: HullStep? = null
    private var dispW = 0; private var dispH = 0; private var rotation = 0
    private var lastTsMs = -1L
    private var windowRaw = ArrayList<RawFrame>()
    private var lostSeen = false
    private var footAutoSeeded = false
    private var tapManual: Pt? = null
    private var tapIsLate = false
    private var lastRawHullTx = 0.0; private var lastRawHullTy = 0.0
    var sizeGuard = SizeGuard(); private set
    @Volatile var sizeMedianPx = 0.0; private set
    /** Delegate en decoder-info voor de analyse-info. */
    @Volatile var delegateUsed = "CPU"; private set
    @Volatile var videoInfo: VideoInfo? = null; private set

    // ---- uitkomst van de momentopnamen ----
    private class Full(val result: AnalysisResult, val atFrame: Int)
    @Volatile private var full: Full? = null
    @Volatile private var spm: Double? = null
    @Volatile private var strokeCount = 0
    @Volatile private var chartIndex: Int? = null
    @Volatile private var bootSource: String? = null
    /** Alle sessiehalen tot nu toe (catch, finish, next, spm), dedupe op catch-tijd; voor het zijspoor-bestand en de vergelijking met de galerij. */
    val sessionStrokes = ArrayList<Stroke>()
    private var lastCatchEmitted = Double.NEGATIVE_INFINITY
    private var lastFinishEmitted = Double.NEGATIVE_INFINITY

    val footSeedPx: Pt? get() = hullStep?.autoSeedPx
    val footReseeds: Int get() = hullStep?.reseeds ?: 0
    val footMode: String get() = if (tapIsLate) "late" else if (hullStep?.autoSeedPx != null) "auto" else "none"
    val bootSourceLabel: String? get() = bootSource
    val hullSkippedFrames: Int get() = hullStep?.skippedFrames ?: 0
    /** (tijd van het venstereinde, SPM) bij elke wijziging, voor de vergelijking met de galerij (replay). */
    val spmTrace = ArrayList<Pair<Double, Double>>()

    /** Voor het zijspoor-bestand: elke verwerkt beeld (ruw) gaat daar naartoe als er opgenomen wordt. */
    @Volatile var frameSink: ((RawFrame) -> Unit)? = null

    fun start() {
        if (running) return
        running = true
        stats.startedAtMs = SystemClock.elapsedRealtime()
        threads = arrayListOf(
            Thread(::poseLoop, "live-pose").apply { priority = Thread.NORM_PRIORITY + 1 },
            Thread(::hullLoop, "live-hull"),
            Thread(::snapshotLoop, "live-snapshot").apply { priority = Thread.MIN_PRIORITY + 1 },
        )
        threads.forEach { it.isDaemon = true; it.start() }
    }

    fun stop() {
        running = false
        signal.release()
        hullQueue.offer(HullJob(pool.obtain() ?: PooledFrame(pool), PersonFollower.Step(null, Roi(0.0, 0.0, 1.0, 1.0), Roi(0.0, 0.0, 1.0, 1.0), 0, true, 0.0, 0.0, 0.0), 0.0, -1.0))
        threads.forEach { it.interrupt() }
        threads.forEach { runCatching { it.join(2000) } }
        threads.clear()
        slot.getAndSet(null)?.release()
        hullQueue.clear()
        autoPose?.close(); autoPose = null; autoCropper?.release(); autoCropper = null; selector.reset(); autoCandidates = emptyList()
        benchPose?.close(); benchPose = null; benchCropper?.release(); benchCropper = null; benchRoi = null
        resetPipeline("stop")
        tracking = false
        pendingTap.set(null); pendingSeed.set(null)
        synchronized(sessionStrokes) { sessionStrokes.clear() }
    }

    /** De coach tikt op de roeier (genormaliseerd in het getoonde beeld) en tikt optioneel op het voetenbord (alleen via "bevries beeld"). */
    fun selectRower(x: Double, y: Double, foot: Pt? = null) {
        pendingTap.set(Tap(Pt(x, y), foot))
    }

    /** Stopt het volgen (de coach wil een andere roeier kiezen). */
    fun clearSelection() {
        // met automatische keuze: een paar seconden wachten, anders kiest hij meteen dezelfde persoon weer
        autoHoldUntilMs = SystemClock.elapsedRealtime() + 4000; selector.reset(); autoCandidates = emptyList()
        keepOnRestart = false
        restartRequested = true
        tracking = false
        pendingTap.set(null)
    }

    /** Optioneel (bevries beeld): de coach wijst het voetenbord aan op het beeld van tijdstip `atTimeSec` (genormaliseerd in het getoonde beeld). */
    fun seedFoot(norm: Pt, atTimeSec: Double) {
        pendingSeed.set(Pt(norm.x * dispW, norm.y * dispH) to atTimeSec)
        tapIsLate = true
        manualSeedPending = true
    }
    @Volatile private var manualSeedPending = false

    /** Zoom of draaiing: beeldverplaatsing is niet meer vergelijkbaar. De volgers beginnen opnieuw (het volgkader blijft). */
    fun viewChanged(zoomFactorChange: Double = 1.0) { zoomFactor = zoomFactorChange; keepOnRestart = true; restartRequested = true }
    @Volatile private var zoomFactor = 1.0
    @Volatile private var keepOnRestart = true

    /** Aanbieden van een beeld (door de bron); een nog niet verwerkt beeld wordt vervangen. De bron geeft de eigen verwijzing uit handen. */
    fun offer(f: PooledFrame) {
        stats.framesIn++
        f.arrivedNs = SystemClock.elapsedRealtimeNanos()
        val old = slot.getAndSet(f)
        if (old != null) { stats.framesDropped++; old.release() } else signal.release()
    }

    /** Zoals [offer], maar wacht tot de poze-draad het vorige beeld heeft opgepakt (replay-pariteit: geen beelden laten vallen). */
    fun offerBlocking(f: PooledFrame) {
        while (running && slot.get() != null) Thread.sleep(1)
        offer(f)
    }

    // ---------------------------------------------------------------- poze-draad
    private fun poseLoop() {
        // de pose is het langzaamste en kritieke stuk: iets boven de gewone prioriteit (de romp-draad blijft gewoon, de momentopnamen op de achtergrond)
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DISPLAY)
        while (running) {
            try { signal.acquire() } catch (_: InterruptedException) { break }
            if (!running) break
            val f = slot.getAndSet(null) ?: continue
            try { processFrame(f) } catch (e: Throwable) {
                android.util.Log.e("RoeiCoach", "live: beeld mislukt", e)
                f.release()
            }
        }
    }

    private fun processFrame(f: PooledFrame) {
        val t0 = System.nanoTime()
        stats.queue.add((SystemClock.elapsedRealtimeNanos() - f.arrivedNs) / 1e6)
        if (restartRequested) {
            restartRequested = false
            // zoom of draaiing: dezelfde roeier opnieuw oppakken (het midden van het volgkader, bij zoom meeverschoven), met nieuwe volgers
            val c = if (keepOnRestart) follower?.currentRoi?.let { Pt(it.x + it.w / 2, it.y + it.h / 2) } else null
            val z = zoomFactor; zoomFactor = 1.0
            zoomChanged = z != 1.0
            resetPipeline(if (zoomChanged) "zoom" else "herstart")
            if (c != null) pendingTap.compareAndSet(null, Tap(Pt((0.5 + (c.x - 0.5) * z).coerceIn(0.02, 0.98), (0.5 + (c.y - 0.5) * z).coerceIn(0.02, 0.98)), null))
        }
        val dw = if (f.rotation == 90 || f.rotation == 270) f.height else f.width
        val dh = if (f.rotation == 90 || f.rotation == 270) f.width else f.height
        if (dw != dispW || dh != dispH || f.rotation != rotation) {
            val had = follower != null
            dispW = dw; dispH = dh; rotation = f.rotation
            videoInfo = VideoInfo(dw, dh, f.rotation, 0.0, "video/avc", 30.0)
            if (had) {
                // een andere beeldrichting: de tik en alle posities horen bij het oude beeld
                resetPipeline("beeldrichting/resolutie ${dispW}x${dispH} rot $rotation"); tracking = false; onEvent(LiveEvent.ViewChanged)
                f.release(); return
            }
        }
        if (benchRoi != null) { processBench(f, t0); return }
        val tap = pendingTap.getAndSet(null)
        if (tap != null) { keepOnRestart = true; beginTracking(tap) }
        val fol = follower
        if (fol == null) {
            if (autoSelect && tap == null) try { runAutoSelect(f) } catch (e: Throwable) { android.util.Log.w("RoeiCoach", "live: automatische roeierkeuze mislukt", e) }
            f.release(); return
        }
        val ts = max(lastTsMs + 1, (f.timeSec * 1000).roundToLong())
        lastTsMs = ts
        val step = fol.process(f.yuv(), f.timeSec, ts)
        if (step.stopped) {
            f.release()
            tracking = false
            follower?.close(); follower = null; hullStep = null
            onEvent(LiveEvent.Lost)
            return
        }
        stats.cropMs = stats.mix(stats.cropMs, step.cropMs, stats.framesDone)
        stats.poseMs = stats.mix(stats.poseMs, step.poseMs, stats.framesDone)
        val ms = (System.nanoTime() - t0) / 1e6
        stats.poseThreadMs = stats.mix(stats.poseThreadMs, ms, stats.framesDone)
        stats.cropYuv.add(step.cropYuvMs); stats.cropBitmap.add(step.cropBitmapMs); stats.mpImage.add(step.mpImageMs); stats.detect.add(step.detectMs)
        stats.convert.add(step.convertMs); stats.rest.add(step.restMs); stats.redetect.add(step.redetectMs); stats.poseThread.add(ms)
        stats.roiSrcPx.add(step.cropSourcePx.toDouble())
        if (step.generalPath) stats.generalPathFrames++
        if (step.lost) stats.lostFrames++
        // romp-stap in de pijplijn: dit beeld gaat naar de romp-draad, de poze-draad pakt meteen het volgende beeld
        val p0 = System.nanoTime()
        try { hullQueue.put(HullJob(f, step, ms, f.timeSec)) } catch (_: InterruptedException) { f.release() }
        stats.hullPut.add((System.nanoTime() - p0) / 1e6)
    }

    /** Zoekt personen op het hele beeld en laat de selector beslissen; bij een winnaar volgt de gewone tik-route ([beginTracking] bij het volgende beeld). */
    private fun runAutoSelect(f: PooledFrame) {
        val pose = autoPose ?: PoseRunner(context, nl.roeicoach.analysis.PoseModel.FULL, preferGpu = false, mode = com.google.mediapipe.tasks.vision.core.RunningMode.IMAGE, numPoses = 5).also { autoPose = it }
        val cr = autoCropper ?: nl.roeicoach.analysis.Cropper().also { autoCropper = it }
        val bmp = cr.crop(f.yuv(), Roi(0.0, 0.0, 1.0, 1.0), rotation, dispW.toDouble(), dispH.toDouble(), 640.0, true)
        val persons = pose.detect(bmp, 0)
        val cands = persons.mapNotNull { p ->
            val m = nl.roeicoach.core.torsoMeasure(p, 0.4, dispW.toDouble(), dispH.toDouble()) ?: return@mapNotNull null
            val vis = intArrayOf(11, 12, 23, 24).toList().mapNotNull { p.getOrNull(it)?.v }.let { if (it.isEmpty()) 0.0 else it.average() }
            AutoSelector.Candidate(m.x, m.y, m.torsoPx / dispH, vis)
        }
        autoCandidates = cands.map { Pt(it.x, it.y) }
        val st = selector.update(f.timeSec, cands, autoStrokeTimes?.invoke() ?: emptyList())
        autoStatus = st
        if (st is AutoSelector.Status.Chosen) {
            selector.reset()
            pendingTap.set(Tap(Pt(st.x, st.y), null))
            onEvent(LiveEvent.AutoSelected(st.x, st.y))
        }
    }

    private fun beginTracking(tap: Tap) {
        resetPipeline("tik")
        val roi = RoiSelection.initialRoiAt(tap.roiCenter.x, tap.roiCenter.y, dispW, dispH)
        follower = PersonFollower(context, dispW.toDouble(), dispH.toDouble(), rotation, VideoAnalyzer.FPS, roi, preferGpu = false, model = nl.roeicoach.analysis.PoseModel.FULL, fastDownscale = true)
        delegateUsed = follower!!.delegateUsed
        hullStep = HullStep(dispW, dispH, rotation, tap.footNorm).also { it.stride = HullStep.Stride.Adaptive }
        tapManual = tap.footNorm
        tracking = true
        lostSeen = false
        onEvent(LiveEvent.Started)
    }

    /** Wist de beeldgeschiedenis en de volgers (na zoom/draaiing of een nieuwe tik); het venster begint opnieuw. */
    /** Aantal herstarts van de pijplijn (het analysevenster wordt dan leeggemaakt) en de reden van de laatste; voor de Analyse-info. */
    @Volatile var resets = 0; private set
    @Volatile var lastResetReason = "-"; private set
    @Volatile private var zoomChanged = false

    private fun resetPipeline(reason: String = "?") {
        resets++; lastResetReason = reason
        synchronized(lock) {
            windowRaw = ArrayList()
            full = null; spm = null; chartIndex = null; bootSource = null
            lastCatchEmitted = Double.NEGATIVE_INFINITY; lastFinishEmitted = Double.NEGATIVE_INFINITY
        }
        follower?.close(); follower = null
        hullStep = null
        footAutoSeeded = false
        seedStatus = "nog geen volledige momentopname"; firstSeedAtSec = null; firstSeedAtStrokes = 0
        sizeGuard.reset()
        lastTsMs = -1
        lastRawHullTx = 0.0; lastRawHullTy = 0.0
    }

    // ---------------------------------------------------------------- benchmark (debug)
    /** Vast kader voor de benchmark (`debug_live_bench`): geen detectie-afhankelijkheid, de pijplijn draait elk beeld op dit kader. */
    @Volatile var benchRoi: Roi? = null; private set
    private var benchPose: PoseRunner? = null
    private var benchCropper: nl.roeicoach.analysis.Cropper? = null

    fun startBench(roi: Roi) {
        stats.startedAtMs = SystemClock.elapsedRealtime()
        benchRoi = roi
        tracking = true
    }

    /**
     * Benchmarkbeeld: uitsnede van het vaste kader (zelfde crop, bitmap, MPImage en model als live), pose mag niets vinden, en de romp-stap op een vast
     * hint (heup = midden van het kader). Dezelfde draden, wachtrijen en tijdmetingen als live; er is geen identiteit, volgkader, herdetectie of momentopname.
     */
    private fun processBench(f: PooledFrame, t0: Long) {
        val roi = benchRoi!!
        val vw = dispW.toDouble(); val vh = dispH.toDouble()
        if (benchPose == null) {
            benchPose = PoseRunner(context, nl.roeicoach.analysis.PoseModel.FULL, preferGpu = false, numPoses = 1)
            benchCropper = nl.roeicoach.analysis.Cropper()
            delegateUsed = benchPose!!.delegateUsed
            hullStep = HullStep(dispW, dispH, rotation, null).also { it.stride = HullStep.Stride.Every }
        }
        val cr = benchCropper!!
        val pose = benchPose!!
        val tc = System.nanoTime()
        val bmp = cr.crop(f.yuv(), roi, rotation, vw, vh, PersonFollower.LONG_SIDE_PX, true)
        val cropMs = (System.nanoTime() - tc) / 1e6
        val ts = max(lastTsMs + 1, (f.timeSec * 1000).roundToLong()); lastTsMs = ts
        val tp = System.nanoTime()
        val persons = pose.detect(bmp, ts).map { nl.roeicoach.core.mapPoseFromRoi(it, roi) }
        val poseMs = (System.nanoTime() - tp) / 1e6
        val srcPx = nl.roeicoach.analysis.CropMath.sourceLongSidePx(roi, f.width, f.height, f.rotation)
        val chosen = persons.firstOrNull()
        val step = PersonFollower.Step(
            chosen, roi, roi, srcPx, false, poseMs, cropMs, 0.0, cr.lastYuvNs / 1e6, cr.lastBitmapNs / 1e6, pose.lastBuildNs / 1e6, pose.lastDetectNs / 1e6, pose.lastConvertNs / 1e6,
            0.0, cr.lastGeneral, chosen == null,
        )
        val ms = (System.nanoTime() - t0) / 1e6
        stats.poseThreadMs = stats.mix(stats.poseThreadMs, ms, stats.framesDone)
        stats.cropMs = stats.mix(stats.cropMs, cropMs, stats.framesDone); stats.poseMs = stats.mix(stats.poseMs, poseMs, stats.framesDone)
        stats.cropYuv.add(step.cropYuvMs); stats.cropBitmap.add(step.cropBitmapMs); stats.mpImage.add(step.mpImageMs); stats.detect.add(step.detectMs)
        stats.convert.add(step.convertMs); stats.rest.add(maxOf(0.0, ms - cropMs - poseMs)); stats.poseThread.add(ms); stats.roiSrcPx.add(srcPx.toDouble())
        if (step.generalPath) stats.generalPathFrames++
        if (chosen == null) stats.lostFrames++
        val hint = nl.roeicoach.core.HullHint(f.timeSec, Pt((roi.x + roi.w / 2) * vw, (roi.y + roi.h / 2) * vh), roi.w * vw / 6.0, null)
        val p0 = System.nanoTime()
        try { hullQueue.put(HullJob(f, step, ms, f.timeSec, hint)) } catch (_: InterruptedException) { f.release() }
        stats.hullPut.add((System.nanoTime() - p0) / 1e6)
    }

    // ---------------------------------------------------------------- romp-draad
    private fun hullLoop() {
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DEFAULT)
        while (running) {
            val job = try { hullQueue.take() } catch (_: InterruptedException) { break }
            if (!running) { job.frame.release(); break }
            try { processHull(job) } catch (e: Throwable) {
                android.util.Log.e("RoeiCoach", "live: romp-stap mislukt", e)
                job.frame.release()
            }
        }
    }

    private fun processHull(job: HullJob) {
        val t0 = System.nanoTime()
        val hs = hullStep
        val f = job.frame
        val step = job.step
        if (hs == null) { f.release(); return }
        // een gevraagde (late) zaaiing van het bootpunt (automatisch of "bevries beeld"), gecorrigeerd voor de beeldverplaatsing sinds het beeld waarop het punt is bepaald
        pendingSeed.getAndSet(null)?.let { (px, atT) ->
            val shifted = shiftSeed(px, atT)
            hs.seedTap(shifted, if (manualSeedPending) false else true)
            manualSeedPending = false
            footAutoSeeded = true
        }
        val vw = dispW.toDouble(); val vh = dispH.toDouble()
        val res = hs.step(f.yuv(), job.benchHint ?: hintFromPose(step.chosen, vw, vh, f.timeSec))
        f.release()
        val raw = RawFrame(stats.framesDone.toInt(), f.timeSec, listOfNotNull(step.chosen), listOf(PersonRoi(0, step.usedRoi)), res.boat, res.tap)
        res.boat?.let { lastRawHullTx = it.tx; lastRawHullTy = it.ty }
        synchronized(lock) {
            res.fillPrev?.let { fp -> val k = windowRaw.lastIndex; if (k >= 0) { val p = windowRaw[k]; windowRaw[k] = RawFrame(p.index, p.timeSec, p.persons, p.rois, fp, p.tap) } }
            windowRaw.add(raw)
            val cutoff = f.timeSec - LiveParams.WINDOW_SEC - 1.0
            var drop = 0
            while (drop < windowRaw.size - 1 && windowRaw[drop].timeSec < cutoff) drop++
            if (drop > 0) windowRaw.subList(0, drop).clear()
        }
        frameSink?.invoke(raw)
        if (res.hullSkipped) stats.hullSkipped++
        val hullMs = (System.nanoTime() - t0) / 1e6
        stats.hullThreadMs = stats.mix(stats.hullThreadMs, hullMs, stats.framesDone)
        stats.hullThread.add(hullMs)
        stats.latencyMs = stats.mix(stats.latencyMs, (SystemClock.elapsedRealtimeNanos() - f.arrivedNs) / 1e6, stats.framesDone)
        hs.timing.let { t ->
            if (t.hullFrames > 0) stats.hullMs = t.hullNs / 1e6 / t.hullFrames
            if (t.tapFrames > 0) stats.tapMs = t.tapNs / 1e6 / t.tapFrames
        }
        stats.framesDone++
        // analyse-fps: de langzaamste van de twee parallelle stappen bepaalt de doorvoer
        if (governor.add(max(job.poseThreadMs, hullMs), f.timeSec)) stats.fpsSwitches++
        step.chosen?.let { p -> nl.roeicoach.core.torsoMeasure(p, 0.4, vw, vh)?.let { sizeGuard.add(it.torsoPx) } }
        sizeMedianPx = sizeGuard.medianPx
        publish(f.timeSec, step.chosen != null, step.roi)
    }

    /** Verplaatst een in het verleden bepaald punt (beeldpixels) mee met de bootverplaatsing (romp-meting) tot nu. */
    private fun shiftSeed(px: Pt, atTimeSec: Double): Pt {
        synchronized(lock) {
            val at = windowRaw.lastOrNull { it.timeSec <= atTimeSec && it.boat != null }?.boat ?: return px
            val now = windowRaw.lastOrNull { it.boat != null }?.boat ?: return px
            return Pt(px.x + (now.tx - at.tx), px.y + (now.ty - at.ty))
        }
    }

    private fun publish(timeSec: Double, hasPerson: Boolean, roi: Roi?) {
        val fl = full
        val result = fl?.let { extend(it.result, timeSec) }
        onView(
            LiveView(
                result, timeSec, hasPerson, roi, sizeGuard.medianPx, sizeGuard.level, spm, strokeCount, chartIndex, bootSource,
                governor.fps, governor.avgMs, lost = !hasPerson && (follower?.missCount ?: 0) >= 10,
            ),
        )
    }

    /**
     * De momentopname loopt iets achter: voor de beelden daarna (hooguit enkele seconden) wordt het skelet gladgestreken uit de laatste 2 s ruwe
     * beelden, en het voetpunt van het been loopt mee met de bootverplaatsing. Alles via dezelfde tekencode als de galerij.
     */
    private fun extend(base: AnalysisResult, timeSec: Double): AnalysisResult {
        val lastT = base.times.lastOrNull() ?: return base
        if (timeSec <= lastT + 1e-6) return base
        val tailRaw: List<RawFrame>
        synchronized(lock) {
            val from = windowRaw.indexOfFirst { it.timeSec >= timeSec - LiveParams.TAIL_SMOOTH_SEC }.let { if (it < 0) windowRaw.size else it }
            tailRaw = ArrayList(windowRaw.subList(from, windowRaw.size))
        }
        val sm = smoothFrames(tailRaw, params.smoothing).filter { it.timeSec > lastT + 1e-6 }
        if (sm.isEmpty()) return base
        val frames = base.frames + sm
        val rawAll = base.raw.frames + tailRaw.filter { it.timeSec > lastT + 1e-6 }
        val lm = base.legs?.let { extendLegs(it, base, sm, tailRaw) }
        val raw = RawExtraction(
            base.raw.video, base.raw.fps, rawAll, base.raw.initialRoi, base.raw.elapsedMs, base.raw.detectedFrames, base.raw.startSec,
            base.raw.decodedWidth, base.raw.decodedHeight, base.raw.cropSourceMinPx, base.raw.cropSourceMaxPx, base.raw.lostEpisodes, base.raw.refound,
            base.raw.timing, base.raw.stoppedAtSec, base.raw.footTapPx, base.raw.footAuto, base.raw.autoReseeds, base.raw.tapLabel, base.raw.tapScale,
        )
        return AnalysisResult(
            base.fileName, base.video, base.fps, base.params, raw, frames, base.track, base.strokes, base.cycles, base.assessed, lm,
            DoubleArray(frames.size) { frames[it].timeSec }, base.coreMs, base.mode, base.hullBoat, base.tapBoat,
        )
    }

    private fun extendLegs(m: LegModel, base: AnalysisResult, sm: List<Frame>, tailRaw: List<RawFrame>): LegModel {
        val n0 = base.frames.size
        val n = n0 + sm.size
        val knee = arrayOfNulls<Pt>(n); val foot = arrayOfNulls<Pt>(n)
        for (i in 0 until n0) { knee[i] = m.knee.getOrNull(i); foot[i] = m.foot.getOrNull(i) }
        val lastFoot = (n0 - 1 downTo 0).firstOrNull { foot[it] != null }
        val b0 = base.raw.frames.getOrNull(lastFoot ?: -1)?.boat
        for (k in sm.indices) {
            val lf = lastFoot ?: break
            val f0 = foot[lf]!!
            val rb = tailRaw.firstOrNull { it.timeSec == sm[k].timeSec }?.boat
            val dx = if (rb != null && b0 != null) rb.tx - b0.tx else 0.0
            val dy = if (rb != null && b0 != null) rb.ty - b0.ty else 0.0
            foot[n0 + k] = Pt(f0.x + dx, f0.y + dy)
        }
        return LegModel(
            knee, foot, m.anchorInfo, m.thighT, m.shankT, m.torsoPx, Array(n) { m.ref.getOrNull(it) ?: m.ref.lastOrNull() },
            DoubleArray(n) { m.footConfidence.getOrElse(it) { m.footConfidence.lastOrNull() ?: 0.0 } }, m.strokes, Array(n) { m.footRel.getOrNull(it) }, m.clampedFraction,
        )
    }

    // ---------------------------------------------------------------- momentopname-draad
    private fun snapshotLoop() {
        // achtergrondprioriteit: de duurste stap mag de poze- en romp-draad nooit ophouden
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
        var lastFullAt = 0L
        var strokesAtFull = 0
        while (running) {
            try { Thread.sleep(LiveParams.FAST_INTERVAL_MS) } catch (_: InterruptedException) { break }
            val frames: List<RawFrame>
            synchronized(lock) { frames = ArrayList(windowRaw) }
            if (!tracking || frames.size < 45 || benchRoi != null) continue
            val endT = frames.last().timeSec
            val startT = endT - LiveParams.WINDOW_SEC
            val win = frames.filter { it.timeSec >= startT }
            val now = SystemClock.elapsedRealtime()
            val fl = full
            // de volledige momentopname is duur: bij een trage kern (emulator, oud toestel) wordt het interval langer, zodat hij de analyse niet ophoudt
            val fullCost = stats.fullMs
            val wantFull = fl == null || now - lastFullAt >= max(LiveParams.FULL_INTERVAL_MS.toDouble(), 3 * fullCost) ||
                (strokeCount > strokesAtFull && now - lastFullAt >= max(LiveParams.FULL_AFTER_STROKE_MIN_MS.toDouble(), 2 * fullCost))
            try {
                if (wantFull) {
                    val t0 = System.nanoTime()
                    // het beenmodel en de beoordeling kosten ~n^2: een korter venster (8 s, ruim 2 halen) houdt ze betaalbaar
                    val fullWin = win.filter { it.timeSec >= endT - LiveParams.FULL_WINDOW_SEC }
                    val raw = LiveRaw.extraction(fullWin, videoInfo ?: continue, hullStep, stats, footAutoSeeded, tapManual, tapIsLate)
                    val r = AnalysisResult.compute("live", raw, params, AnalysisMode.Live)
                    val ms = (System.nanoTime() - t0) / 1e6
                    stats.fullMs = stats.mix(stats.fullMs, ms, stats.fullCount.toLong()); stats.fullCount++
                    lastFullAt = SystemClock.elapsedRealtime()
                    full = Full(r, fullWin.size)
                    acceptStrokes(r.strokeList, endT - LiveParams.FULL_WINDOW_SEC, endT, overwrite = false)
                    strokesAtFull = strokeCount
                    val prof = r.assessed?.profiles
                    chartIndex = prof?.indexOfLast { it.valid }?.takeIf { it >= 0 }
                    bootSource = bootLabel(r)
                    maybeSeedFoot(r)
                } else {
                    val t0 = System.nanoTime()
                    val a = analyse(win, VideoSize(dispW.toDouble(), dispH.toDouble()), paramsForMode(AnalysisMode.Live, params).analysis)
                    stats.fastMs = stats.mix(stats.fastMs, (System.nanoTime() - t0) / 1e6, stats.framesDone / 10)
                    acceptStrokes(a.derived.strokes.strokes, startT, endT, a.derived.strokes.catches.map { it.timeSec }, a.derived.strokes.finishes.map { it.timeSec })
                }
            } catch (e: Throwable) {
                android.util.Log.e("RoeiCoach", "live: momentopname mislukt", e)
            }
        }
    }

    private fun bootLabel(r: AnalysisResult): String? {
        val q = r.assessed?.profiles?.lastOrNull { it.valid }?.quality ?: return r.boatSource?.id
        return if (q.source == BoatKind.Tap && r.raw.tapLabel != null) r.raw.tapLabel else q.source.id
    }

    /**
     * Neemt halen uit een momentopname over in de sessie: alleen halen die niet aan de rand van het venster liggen (daar is de haaldetectie
     * onvolledig) en nog niet bekend zijn (dedupe op catch-tijd). Meldt nieuwe catches en finishes voor de flits.
     */
    private fun acceptStrokes(strokes: List<Stroke>, startT: Double, endT: Double, catches: List<Double>? = null, finishes: List<Double>? = null, overwrite: Boolean = true) {
        val c = catches ?: strokes.map { it.catchTimeSec }
        val fi = finishes ?: strokes.map { it.finishTimeSec }
        c.maxOrNull()?.let { if (it > lastCatchEmitted + 0.3) { lastCatchEmitted = it; onEvent(LiveEvent.Catch(it)) } }
        fi.maxOrNull()?.let { if (it > lastFinishEmitted + 0.3) { lastFinishEmitted = it; onEvent(LiveEvent.Finish(it)) } }
        synchronized(sessionStrokes) {
            for (s in strokes) {
                if (s.catchTimeSec < startT + 1.5 && startT > 0.5) continue
                if (s.nextCatchTimeSec > endT - 0.3) continue
                if (sessionStrokes.any { kotlin.math.abs(it.catchTimeSec - s.catchTimeSec) < 0.6 }) {
                    val k = sessionStrokes.indexOfFirst { kotlin.math.abs(it.catchTimeSec - s.catchTimeSec) < 0.6 }
                    if (overwrite) sessionStrokes[k] = s // de nieuwste uitkomst telt (meer context)
                } else sessionStrokes.add(s)
            }
            sessionStrokes.sortBy { it.catchTimeSec }
            strokeCount = sessionStrokes.size
            val newSpm = sessionStrokes.lastOrNull()?.rollingSpmRobust
            if (newSpm != null && newSpm != spm) synchronized(spmTrace) { spmTrace.add(endT to newSpm) }
            spm = newSpm
        }
    }

    /** Debug (replay): negeer het beenmodel voor het zaaien, om de noodschatting uit de heup te testen. */
    @Volatile var debugNoLegSeed = false

    /** Waarom het bootpunt nu (nog) niet gezaaid is, of "gezaaid"; voor de Analyse-info. */
    @Volatile var seedStatus = "nog geen volledige momentopname"; private set
    /** Wanneer (beeldtijd) en na hoeveel halen het bootpunt voor het eerst is gezaaid; voor de replay-controle. */
    @Volatile var firstSeedAtSec: Double? = null; private set
    @Volatile var firstSeedAtStrokes = 0; private set

    /** Automatisch bootpunt (zie [AutoFoot]): zaait de volger na de eerste halen of als hij zijn vertrouwen verloor. */
    private fun maybeSeedFoot(r: AnalysisResult) {
        val hs = hullStep ?: run { seedStatus = "geen bootpuntvolger (analyse niet actief)"; return }
        if (tapManual != null || manualSeedPending) { seedStatus = "getikt door de coach"; return }
        if (hs.tapActive && !hs.tapLost) { seedStatus = "gezaaid, volger actief"; return }
        if (pendingSeed.get() != null) return
        var (seed, reason) = if (debugNoLegSeed) (null to "beenlengtes onbekend (debug: beenmodel genegeerd)") else AutoFoot.seedDiagnose(r.legs, r.frames, r.strokeList.size)
        var how = "gezaaid"
        if (seed == null && r.strokeList.size >= AutoFoot.MIN_STROKES && reason?.startsWith("te weinig halen") != true && reason?.startsWith("geen roeier") != true) {
            // het beenmodel geeft geen voetpunt (enkels/knieën onzichtbaar, bijv. een scherm gefilmd): schat de voet uit de heup en de looprichting
            seed = AutoFoot.fallbackFromHip(r.frames, r.track, r.video.width.toDouble(), r.video.height.toDouble())
            if (seed != null) how = "gezaaid (heupschatting; beenmodel: $reason)"
        }
        if (seed == null) { seedStatus = reason ?: "onbekend"; return }
        pendingSeed.set(seed.px to seed.timeSec)
        seedStatus = how
        if (firstSeedAtSec == null) { firstSeedAtSec = seed.timeSec; firstSeedAtStrokes = sessionStrokes.size.coerceAtLeast(r.strokeList.size) }
    }
}

/** Bouwt de [RawExtraction] voor een live-venster (`AnalysisResult.compute` verwacht die). */
internal object LiveRaw {
    fun extraction(win: List<RawFrame>, video: VideoInfo, hull: HullStep?, stats: LiveStats, footAuto: Boolean, tapManual: Pt?, late: Boolean): RawExtraction {
        val timing = Timing(
            decodeMs = 0, cropMs = 0, poseMs = 0, redetectMs = 0, decoderName = null, decoderHardware = null, softwareFallback = false, delegate = "CPU",
            torsoMedianPx = 0.0, torsoMinPx = 0.0, cropMedianPx = 0.0, cropMinPx = 0.0, hull = hull?.timing,
        )
        val seed = hull?.autoSeedPx
        val autoSeeded = footAuto && tapManual == null && seed != null
        return RawExtraction(
            video, 30.0, win, Roi(0.0, 0.0, 1.0, 1.0), 0, win.count { it.persons.isNotEmpty() }, win.firstOrNull()?.timeSec ?: 0.0,
            video.width, video.height, 0, 0, 0, 0, timing, null,
            footTapPx = if (tapManual != null) Pt(tapManual.x * video.width, tapManual.y * video.height) else seed,
            footAuto = autoSeeded, autoReseeds = hull?.reseeds ?: 0,
            tapLabel = if (autoSeeded) (if (late) "tap-late" else "tap-auto") else null,
            tapScale = if (autoSeeded && !late) AutoFoot.AUTO_CONFIDENCE_SCALE else 1.0,
        )
    }
}
