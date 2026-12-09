package nl.roeicoach.live

import android.content.Context
import android.os.SystemClock
import nl.roeicoach.analysis.PersonFollower
import nl.roeicoach.analysis.PoseRunner
import nl.roeicoach.video.AutoSelector
import nl.roeicoach.analysis.VideoAnalyzer
import nl.roeicoach.core.AnalysisMode
import nl.roeicoach.core.PersonRoi
import nl.roeicoach.core.LiveRatio
import nl.roeicoach.core.Pt
import nl.roeicoach.core.RawFrame
import nl.roeicoach.core.Roi
import nl.roeicoach.core.Stroke
import nl.roeicoach.core.VideoSize
import nl.roeicoach.core.analyse
import nl.roeicoach.core.paramsForMode
import nl.roeicoach.core.withEventDefinition
import nl.roeicoach.video.RoiSelection
import nl.roeicoach.video.VideoInfo
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.max
import kotlin.math.roundToLong

/** Wat het scherm van de live-analyse nodig heeft voor één beeld. */
class LiveView(
    val timeSec: Double,
    val hasPerson: Boolean,
    /** Volgkader (genormaliseerd), voor een stippellijn rond de roeier. */
    val roi: Roi?,
    val torsoPx: Double,
    val sizeLevel: SizeLevel,
    /** Voortschrijdende SPM (laatste haal), null = nog onbekend. */
    val spm: Double?,
    val strokeCount: Int,
    /** Recover per haal (som over de laatste [nl.roeicoach.core.LiveRatio.WINDOW] halen, "1 : x"), null = nog onbekend. */
    val ratio: Double?,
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
    /** Opgesplitste tijden per beeld (ms). `queue` = wachttijd van het beeld voor de poze-draad hem pakt. */
    val copy = Acc(); val queue = Acc(); val cropYuv = Acc(); val cropBitmap = Acc(); val mpImage = Acc(); val detect = Acc(); val convert = Acc()
    val rest = Acc(); val redetect = Acc(); val poseThread = Acc(); val roiSrcPx = Acc()
    @Volatile var generalPathFrames = 0L
    @Volatile var lostFrames = 0L
    @Volatile var framesIn = 0L        // door de bron aangeboden (na fps-filter)
    @Volatile var framesDropped = 0L   // aangeboden maar vervangen door een nieuwer beeld
    @Volatile var framesDone = 0L
    @Volatile var cropMs = 0.0; @Volatile var poseMs = 0.0; @Volatile var fastMs = 0.0
    @Volatile var poseThreadMs = 0.0
    @Volatile var latencyMs = 0.0
    /** Kopie van het camerabeeld naar onze buffers (camera-draad), ms per beeld. */
    @Volatile var copyMs = 0.0
    @Volatile var fpsSwitches = 0
    @Volatile var startedAtMs = 0L
    private val ema = 0.05
    fun mix(old: Double, v: Double, n: Long) = if (n < 5) v else old + ema * (v - old)
}

/**
 * De live-analyse (sinds 0.8.0 de eenvoudige Live-stand): beelden (YUV) in, per beeld de pose van de gekozen roeier en daaruit tempo en verhouding haal : recover uit.
 * Dezelfde haaldetectie als de galerij (`detectStrokes` met robuuste SPM), maar causaal en over de laatste [LiveParams.WINDOW_SEC] seconden. Geen skelet, geen romp- of
 * voetpuntvolger, geen beenmodel en geen volledige beoordeling meer: de uitgebreide analyse volgt achteraf op de opgeslagen video (zwaar model).
 *
 *  - poze-draad: uitsnede van de volgcamera en MediaPipe (`PersonFollower`, full-model op [LiveParams.FPS_FULL] fps);
 *  - momentopname-draad (lage prioriteit): haaldetectie en tempo elke [LiveParams.FAST_INTERVAL_MS] (goedkoop, enkele ms).
 *
 * Backpressure: tussen bron en poze-draad een enkele plek met alleen het laatste beeld (oudere worden vervangen). De camera-bron levert alleen een beeld
 * aan als er een vrije buffer is.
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
    private var threads = ArrayList<Thread>()

    private class Tap(val roiCenter: Pt)

    // ---- vraag van buiten ----
    private val pendingTap = AtomicReference<Tap?>(null)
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

    // ---- toestand van de pijplijn ----
    private var follower: PersonFollower? = null
    private var dispW = 0; private var dispH = 0; private var rotation = 0
    private var lastTsMs = -1L
    private var windowRaw = ArrayList<RawFrame>()
    var sizeGuard = SizeGuard(); private set
    @Volatile var sizeMedianPx = 0.0; private set
    /** Delegate en decoder-info voor de analyse-info. */
    @Volatile var delegateUsed = "CPU"; private set
    @Volatile var videoInfo: VideoInfo? = null; private set

    // ---- uitkomst van de haaldetectie ----
    @Volatile private var spm: Double? = null
    @Volatile private var ratio: Double? = null
    @Volatile private var strokeCount = 0
    /** Alle sessiehalen tot nu toe (catch, finish, next, spm), dedupe op catch-tijd; voor het zijspoor-bestand en de vergelijking met de galerij. */
    val sessionStrokes = ArrayList<Stroke>()
    private var lastCatchEmitted = Double.NEGATIVE_INFINITY
    private var lastFinishEmitted = Double.NEGATIVE_INFINITY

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
            Thread(::snapshotLoop, "live-snapshot").apply { priority = Thread.MIN_PRIORITY + 1 },
        )
        threads.forEach { it.isDaemon = true; it.start() }
    }

    fun stop() {
        running = false
        signal.release()
        threads.forEach { it.interrupt() }
        threads.forEach { runCatching { it.join(2000) } }
        threads.clear()
        slot.getAndSet(null)?.release()
        autoPose?.close(); autoPose = null; autoCropper?.release(); autoCropper = null; selector.reset(); autoCandidates = emptyList()
        resetPipeline("stop")
        tracking = false
        pendingTap.set(null)
        synchronized(sessionStrokes) { sessionStrokes.clear() }
    }

    /** De coach tikt op de roeier (genormaliseerd in het getoonde beeld). */
    fun selectRower(x: Double, y: Double) {
        pendingTap.set(Tap(Pt(x, y)))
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

    /** Zoom of draaiing: beeldverplaatsing is niet meer vergelijkbaar. De volger begint opnieuw (het volgkader blijft). */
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
        // de pose is het langzaamste en kritieke stuk: iets boven de gewone prioriteit (de momentopnamen op de achtergrond)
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
            // zoom of draaiing: dezelfde roeier opnieuw oppakken (het midden van het volgkader, bij zoom meeverschoven), met een nieuwe volger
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
                // een andere beeldrichting: de tik en alle posities horen bij het oude beeld
                resetPipeline("beeldrichting/resolutie ${dispW}x${dispH} rot $rotation"); tracking = false; onEvent(LiveEvent.ViewChanged)
                f.release(); return
            }
        }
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
            follower?.close(); follower = null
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
        finishFrame(f, step, ms)
    }

    /** Zoekt personen op het hele beeld en laat de selector beslissen; bij een winnaar volgt de gewone tik-route ([beginTracking] bij het volgende beeld). */
    private fun runAutoSelect(f: PooledFrame) {
        val pose = autoPose ?: PoseRunner(context, nl.roeicoach.analysis.PoseModel.forUse(nl.roeicoach.analysis.PoseUse.FindPersons), preferGpu = false, mode = com.google.mediapipe.tasks.vision.core.RunningMode.IMAGE, numPoses = 5).also { autoPose = it }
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
            pendingTap.set(Tap(Pt(st.x, st.y)))
            onEvent(LiveEvent.AutoSelected(st.x, st.y))
        }
    }

    private fun beginTracking(tap: Tap) {
        resetPipeline("tik")
        val roi = RoiSelection.initialRoiAt(tap.roiCenter.x, tap.roiCenter.y, dispW, dispH)
        follower = PersonFollower(context, dispW.toDouble(), dispH.toDouble(), rotation, VideoAnalyzer.FPS, roi, preferGpu = false, model = nl.roeicoach.analysis.PoseModel.forUse(nl.roeicoach.analysis.PoseUse.Live), fastDownscale = true)
        delegateUsed = follower!!.delegateUsed
        tracking = true
        onEvent(LiveEvent.Started)
    }

    /** Aantal herstarts van de pijplijn (het analysevenster wordt dan leeggemaakt) en de reden van de laatste; voor de Analyse-info. */
    @Volatile var resets = 0; private set
    @Volatile var lastResetReason = "-"; private set

    /** Wist de beeldgeschiedenis en de volger (na zoom/draaiing of een nieuwe tik); het venster begint opnieuw. */
    private fun resetPipeline(reason: String = "?") {
        resets++; lastResetReason = reason
        synchronized(lock) {
            windowRaw = ArrayList()
            spm = null; ratio = null
            lastCatchEmitted = Double.NEGATIVE_INFINITY; lastFinishEmitted = Double.NEGATIVE_INFINITY
        }
        follower?.close(); follower = null
        sizeGuard.reset()
        lastTsMs = -1
    }

    /** Het beeld is verwerkt: de pose gaat in het venster en naar het zijspoor, daarna de meldingen. (Geen romp- of bootpuntstap meer.) */
    private fun finishFrame(f: PooledFrame, step: PersonFollower.Step, poseThreadMs: Double) {
        f.release()
        val raw = RawFrame(stats.framesDone.toInt(), f.timeSec, listOfNotNull(step.chosen), listOf(PersonRoi(0, step.usedRoi)))
        synchronized(lock) {
            windowRaw.add(raw)
            val cutoff = f.timeSec - LiveParams.WINDOW_SEC - 1.0
            var drop = 0
            while (drop < windowRaw.size - 1 && windowRaw[drop].timeSec < cutoff) drop++
            if (drop > 0) windowRaw.subList(0, drop).clear()
        }
        frameSink?.invoke(raw)
        stats.latencyMs = stats.mix(stats.latencyMs, (SystemClock.elapsedRealtimeNanos() - f.arrivedNs) / 1e6, stats.framesDone)
        stats.framesDone++
        if (governor.add(poseThreadMs, f.timeSec)) stats.fpsSwitches++
        step.chosen?.let { p -> nl.roeicoach.core.torsoMeasure(p, 0.4, dispW.toDouble(), dispH.toDouble())?.let { sizeGuard.add(it.torsoPx) } }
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

    // ---------------------------------------------------------------- momentopname-draad
    private fun snapshotLoop() {
        // achtergrondprioriteit: de haaldetectie mag de poze-draad nooit ophouden
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
        while (running) {
            try { Thread.sleep(LiveParams.FAST_INTERVAL_MS) } catch (_: InterruptedException) { break }
            val frames: List<RawFrame>
            synchronized(lock) { frames = ArrayList(windowRaw) }
            if (!tracking || frames.size < 30) continue
            val endT = frames.last().timeSec
            val startT = endT - LiveParams.WINDOW_SEC
            val win = frames.filter { it.timeSec >= startT }
            try {
                val t0 = System.nanoTime()
                // inpik/uitpik: de instelling (experimenteel) bepaalt waar catch en finish liggen; de handextrema zijn de standaard
                val def = nl.roeicoach.ui.AppSettings.get(context).eventDefinition
                val a = analyse(win, VideoSize(dispW.toDouble(), dispH.toDouble()), paramsForMode(AnalysisMode.Live, params.withEventDefinition(def)).analysis)
                stats.fastMs = stats.mix(stats.fastMs, (System.nanoTime() - t0) / 1e6, stats.framesDone / 10)
                acceptStrokes(a.derived.strokes.strokes, startT, endT, a.derived.strokes.catches.map { it.timeSec }, a.derived.strokes.finishes.map { it.timeSec })
            } catch (e: Throwable) {
                android.util.Log.e("RoeiCoach", "live: haaldetectie mislukt", e)
            }
        }
    }

    /**
     * Neemt halen uit een momentopname over in de sessie: alleen halen die niet aan de rand van het venster liggen (daar is de haaldetectie
     * onvolledig) en nog niet bekend zijn (dedupe op catch-tijd). Meldt nieuwe catches en finishes voor de flits.
     */
    private fun acceptStrokes(strokes: List<Stroke>, startT: Double, endT: Double, catches: List<Double>, finishes: List<Double>) {
        catches.maxOrNull()?.let { if (it > lastCatchEmitted + 0.3) { lastCatchEmitted = it; onEvent(LiveEvent.Catch(it)) } }
        finishes.maxOrNull()?.let { if (it > lastFinishEmitted + 0.3) { lastFinishEmitted = it; onEvent(LiveEvent.Finish(it)) } }
        synchronized(sessionStrokes) {
            for (s in strokes) {
                if (s.catchTimeSec < startT + 1.5 && startT > 0.5) continue
                if (s.nextCatchTimeSec > endT - 0.3) continue
                val k = sessionStrokes.indexOfFirst { kotlin.math.abs(it.catchTimeSec - s.catchTimeSec) < 0.6 }
                if (k >= 0) sessionStrokes[k] = s // de nieuwste uitkomst telt (meer context)
                else sessionStrokes.add(s)
            }
            sessionStrokes.sortBy { it.catchTimeSec }
            strokeCount = sessionStrokes.size
            val newSpm = sessionStrokes.lastOrNull()?.rollingSpmRobust
            if (newSpm != null && newSpm != spm) synchronized(spmTrace) { spmTrace.add(endT to newSpm) }
            spm = newSpm
            ratio = LiveRatio.recoveryPerDrive(sessionStrokes)
        }
    }
}
