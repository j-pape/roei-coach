package nl.roeicoach.analysis

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import com.google.mediapipe.tasks.vision.core.RunningMode
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import nl.roeicoach.core.DEFAULT_PARAMS
import nl.roeicoach.core.DEFAULT_ROI_PARAMS
import nl.roeicoach.core.PersonRoi
import nl.roeicoach.core.Pt
import nl.roeicoach.core.hintFromPose
import nl.roeicoach.core.Pose
import nl.roeicoach.core.RawFrame
import nl.roeicoach.core.Roi
import nl.roeicoach.core.RoiTracker
import nl.roeicoach.core.RoiTrackerContext
import nl.roeicoach.core.clampRoi
import nl.roeicoach.core.cropSizePx
import nl.roeicoach.core.mapPoseFromRoi
import nl.roeicoach.core.torsoMeasure
import nl.roeicoach.video.FrameRaster
import nl.roeicoach.video.PersonPick
import nl.roeicoach.video.VideoDecoder
import nl.roeicoach.video.VideoInfo
import nl.roeicoach.video.YuvCrop
import nl.roeicoach.video.YuvFrame
import kotlin.math.roundToLong

/** Uitkomst van de beeldverwerking: ruwe landmarks per rasterframe (de invoer van de rekenkern in :core). */
/** Tijdsverdeling van de beeldverwerking (ms totaal) en meetwaarden voor de analyse-info. */
class Timing(
    val decodeMs: Long,
    val cropMs: Long,
    val poseMs: Long,
    val redetectMs: Long,
    val decoderName: String?,
    val decoderHardware: Boolean?,
    val softwareFallback: Boolean,
    val delegate: String,
    /** Romplengte (schouder-heup) in bronpixels over de frames met roeier, en de lange zijde van de uitsnede in bronpixels. */
    val torsoMedianPx: Double,
    val torsoMinPx: Double,
    val cropMedianPx: Double,
    val cropMinPx: Double,
    /** Pixelstap romp- en bootpunt-volgen (zie [HullStep]); null als die niet draaide. */
    val hull: HullTiming? = null,
)

class RawExtraction(
    val video: VideoInfo,
    val fps: Double,
    val frames: List<RawFrame>,
    val initialRoi: Roi,
    /** Tijd die de beeldverwerking duurde (decoderen, knippen, MediaPipe), in ms. */
    val elapsedMs: Long,
    val detectedFrames: Int,
    val startSec: Double,
    /** Afmetingen van het gedecodeerde bronframe (bewijs dat op volle resolutie wordt geknipt) en de kleinste/grootste uitsnede in bronpixels. */
    val decodedWidth: Int,
    val decodedHeight: Int,
    val cropSourceMinPx: Int,
    val cropSourceMaxPx: Int,
    /** Aantal keer dat de roeier 10 of meer beelden achtereen kwijt was en hoe vaak hij met een herdetectie terug is gevonden. */
    val lostEpisodes: Int,
    val refound: Int,
    val timing: Timing,
    /** Tijd waarop de analyse is gestopt omdat de roeier te lang kwijt was (identiteit niet meer te garanderen); null = hele video. */
    val stoppedAtSec: Double?,
    /** Getikt bootpunt (voetenbord of boeg) in pixels van het getoonde beeld op het eerste beeld van de analyse; null = niet aangewezen. */
    val footTapPx: Pt? = null,
) {
    val trackedFraction: Double get() = if (frames.isEmpty()) 0.0 else detectedFrames.toDouble() / frames.size
}

/** Bitmap + pixelbuffer die hergebruikt worden zolang de uitsnede even groot blijft. */
private class Cropper {
    private var bitmap: Bitmap? = null
    private var pixels = IntArray(0)

    fun crop(frame: YuvFrame, roi: Roi, rotation: Int, vw: Double, vh: Double, longSide: Double): Bitmap {
        val size = cropSizePx(roi, vw, vh, longSide)
        var b = bitmap
        if (b == null || b.width != size.width || b.height != size.height) {
            b?.recycle()
            b = Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888)
            bitmap = b
            pixels = IntArray(size.width * size.height)
        }
        YuvCrop.cropToArgb(frame, roi, rotation, size.width, size.height, pixels)
        b!!.setPixels(pixels, 0, size.width, 0, 0, size.width, size.height)
        return b
    }

    fun release() { bitmap?.recycle(); bitmap = null }
}

/**
 * Beeldverwerking per video: decoderen op het analyseraster, per frame de uitsnede van de volgcamera (Roi uit :core) op volle
 * resolutie knippen, door MediaPipe halen en de landmarks terugzetten naar beeldcoördinaten. Zelfde keten als
 * lab/src/pose/videoAnalysis.ts (zonder romp-volgen), met twee uitbreidingen voor identiteit:
 *  - ziet MediaPipe in de uitsnede meerdere personen (ploeg), dan telt de persoon het dichtst bij de vorige positie, niet de grootste;
 *  - is de roeier 10 beelden achtereen kwijt, dan volgt elke 10 beelden een herdetectie op een ruimere uitsnede rond de laatste positie
 *    (na 30 beelden op het volledige beeld) en blijft het kader daarna op de persoon die er het dichtst bij ligt. De verlies-episodes
 *    worden geteld en eerlijk getoond.
 */
object VideoAnalyzer {
    const val FPS = 30.0
    const val LONG_SIDE_PX = 512.0
    private const val WIDE_LONG_SIDE_PX = 768.0
    private const val LOST_AFTER = 10
    private const val REDETECT_EVERY = 10
    private const val FULL_FRAME_AFTER = 30
    /**
     * Eén persoon in de uitsnede, zoals het lab: meer personen (numPoses > 1) verandert de MediaPipe-uitkomst merkbaar (J06: 3 px mediane
     * landmarkafwijking en slechtere SPM, tegen < 1 px bij numPoses = 1). Identiteit wordt bewaakt met een sprongcontrole en herdetectie.
     */
    private const val NUM_POSES = 1
    /** Een persoon die verder dan zoveel romplengtes van het midden van het volgkader staat is een andere persoon (sprong), tenzij we al kwijt zijn. */
    private const val JUMP_GATE_TORSOS = 2.5
    /** Zoveel beelden achtereen kwijt (2 s): de positie zegt niets meer en een andere persoon zou worden gevolgd, dus stoppen en de coach laten kiezen. */
    private const val ABORT_AFTER = 60
    /** Na verlies telt een kandidaat alleen als hij binnen zoveel romplengtes van de laatste positie ligt. */
    private const val REACQUIRE_GATE_TORSOS = 2.5

    private class LostTooLong : RuntimeException()

    suspend fun extract(
        context: Context,
        uri: Uri,
        initialRoi: Roi,
        startSec: Double = 0.0,
        fps: Double = FPS,
        preferGpu: Boolean = false,
        /** Getikt bootpunt (voetenbord of boeg), genormaliseerd in het getoonde beeld op het beeld waar de analyse begint; null = overgeslagen. */
        footTap: Pt? = null,
        /** Romp-volgen aan (standaard); uit alleen voor vergelijkingen. */
        hullTracking: Boolean = true,
        onProgress: (done: Int, total: Int) -> Unit,
    ): RawExtraction {
        val decoder = VideoDecoder(context, uri)
        val info = decoder.probe()
        val first = FrameRaster.firstIndexAtOrAfter(startSec, fps)
        val total = maxOf(0, FrameRaster.frameCount(info.durationSec, fps) - first)
        val vw = info.width.toDouble()
        val vh = info.height.toDouble()
        val ctx = RoiTrackerContext(vw, vh, fps)
        val hullStep = if (hullTracking) HullStep(info.width, info.height, info.rotation, footTap) else null
        var tracker = RoiTracker(initialRoi, DEFAULT_ROI_PARAMS, ctx)
        val frames = ArrayList<RawFrame>(total)
        val started = SystemClock.elapsedRealtime()
        val main = Cropper()
        val wideCropper = Cropper()
        var wide: PoseRunner? = null
        var detected = 0
        var misses = 0
        var lostEpisodes = 0
        var refound = 0
        var lastX = initialRoi.x + initialRoi.w / 2
        var lastY = initialRoi.y + initialRoi.h / 2
        var lastRoi = initialRoi
        var lastTorsoPx = 0.0
        var decW = 0
        var decH = 0
        var cropMin = Int.MAX_VALUE
        var cropMax = 0
        var stoppedAt: Double? = null
        var cropNs = 0L
        var delegateUsed = "CPU"
        var poseNs = 0L
        var redetectNs = 0L
        val torsos = ArrayList<Double>()
        val crops = ArrayList<Double>()
        var firstMissPts = 0.0
        try {
            try {
            PoseRunner(context, preferGpu = preferGpu, numPoses = NUM_POSES).use { pose ->
                delegateUsed = pose.delegateUsed
                decoder.decodeRaster(fps, startSec) { i, pts, frame ->
                    currentCoroutineContext().ensureActive()
                    decW = frame.width; decH = frame.height
                    val roi = tracker.roi
                    val tc0 = System.nanoTime()
                    val bmp = main.crop(frame, roi, info.rotation, vw, vh, LONG_SIDE_PX)
                    cropNs += System.nanoTime() - tc0
                    val srcPx = CropMath.sourceLongSidePx(roi, frame.width, frame.height, info.rotation)
                    cropMin = minOf(cropMin, srcPx); cropMax = maxOf(cropMax, srcPx); crops.add(srcPx.toDouble())
                    // tijdstempel in ms op het nominale raster, strikt oplopend (vereist door MediaPipe in VIDEO-modus)
                    val ts = (FrameRaster.nominalTimeSec(i, fps) * 1000).roundToLong()
                    val tp0 = System.nanoTime()
                    val persons = pose.detect(bmp, ts).map { mapPoseFromRoi(it, roi) }
                    poseNs += System.nanoTime() - tp0
                    // identiteit: de persoon het dichtst bij de vorige positie (het midden van het volgkader)
                    val gate = if (misses >= LOST_AFTER && lastTorsoPx > 0) REACQUIRE_GATE_TORSOS * lastTorsoPx else Double.MAX_VALUE
                    val near = if (gate == Double.MAX_VALUE) PersonPick.nearest(persons, roi.x + roi.w / 2, roi.y + roi.h / 2, vw, vh)
                    else PersonPick.nearest(persons, lastX, lastY, vw, vh, gate)
                    var chosen: Pose? = persons.getOrNull(near)
                    if (chosen != null && misses == 0) {
                        // sprongcontrole: een andere persoon dan de gevolgde (bijv. in een ploeg) telt niet mee
                        val c = PersonPick.centre(chosen, vw, vh)
                        val t = torsoMeasure(chosen, 0.4, vw, vh)?.torsoPx ?: lastTorsoPx
                        if (c != null && t > 0 && kotlin.math.hypot((c.x - (roi.x + roi.w / 2)) * vw, (c.y - (roi.y + roi.h / 2)) * vh) > JUMP_GATE_TORSOS * t) chosen = null
                    }
                    var usedRoi = roi
                    if (chosen == null) {
                        if (misses == 0) firstMissPts = pts
                        misses++
                        if (misses >= ABORT_AFTER) { stoppedAt = firstMissPts; throw LostTooLong() }
                        if (misses >= LOST_AFTER && (misses - LOST_AFTER) % REDETECT_EVERY == 0) {
                            if (misses == LOST_AFTER) lostEpisodes++
                            val full = misses - LOST_AFTER >= FULL_FRAME_AFTER - LOST_AFTER
                            val region = if (full) Roi(0.0, 0.0, 1.0, 1.0)
                            else clampRoi(Roi(lastX - 1.5 * lastRoi.w, lastY - 1.5 * lastRoi.h, 3 * lastRoi.w, 3 * lastRoi.h))
                            val tr0 = System.nanoTime()
                            if (wide == null) wide = PoseRunner(context, mode = RunningMode.IMAGE, numPoses = 5)
                            val wb = wideCropper.crop(frame, region, info.rotation, vw, vh, WIDE_LONG_SIDE_PX)
                            val cands = wide!!.detect(wb, 0).map { mapPoseFromRoi(it, region) }
                            // bij het volledige beeld alleen binnen 8 romplengtes van de laatste positie (anders is het waarschijnlijk een ander)
                            val maxD = if (full && lastTorsoPx > 0) 8 * lastTorsoPx else Double.MAX_VALUE
                            val k = PersonPick.nearest(cands, lastX, lastY, vw, vh, maxD)
                            redetectNs += System.nanoTime() - tr0
                            if (k >= 0) {
                                chosen = cands[k]
                                usedRoi = region
                                refound++
                                val c = PersonPick.centre(chosen, vw, vh)!!
                                tracker = RoiTracker(clampRoi(Roi(c.x - lastRoi.w / 2, c.y - lastRoi.h / 2, lastRoi.w, lastRoi.h)), DEFAULT_ROI_PARAMS, ctx)
                            }
                        }
                    }
                    if (chosen != null) {
                        misses = 0
                        detected++
                        PersonPick.centre(chosen, vw, vh)?.let { lastX = it.x; lastY = it.y }
                        torsoMeasure(chosen, 0.4, vw, vh)?.let { lastTorsoPx = it.torsoPx; torsos.add(it.torsoPx) }
                        if (usedRoi === roi) lastRoi = roi
                    }
                    tracker.update(chosen)
                    // pixelstap: romp en getikt bootpunt, met de pose van dit beeld als hint (heup, romplengte, lichaamsomlijning)
                    val step = hullStep?.step(frame, hintFromPose(chosen, vw, vh, pts))
                    frames.add(RawFrame(i, pts, listOfNotNull(chosen), listOf(PersonRoi(0, usedRoi)), step?.boat, step?.tap))
                    onProgress(frames.size, total)
                }
            }
            } catch (_: LostTooLong) {
            }
        } finally {
            main.release(); wideCropper.release(); wide?.close()
        }
        val elapsed = SystemClock.elapsedRealtime() - started
        fun med(a: List<Double>) = if (a.isEmpty()) 0.0 else a.sorted()[a.size / 2]
        val hullTiming = hullStep?.timing
        val timing = Timing(
            decodeMs = maxOf(0L, elapsed - (cropNs + poseNs + redetectNs + (hullTiming?.let { it.hullNs + it.tapNs } ?: 0L)) / 1_000_000), cropMs = cropNs / 1_000_000, poseMs = poseNs / 1_000_000,
            redetectMs = redetectNs / 1_000_000, decoderName = decoder.decoderName, decoderHardware = decoder.decoderHardware,
            softwareFallback = decoder.softwareFallback, delegate = delegateUsed, torsoMedianPx = med(torsos), torsoMinPx = torsos.minOrNull() ?: 0.0,
            cropMedianPx = med(crops), cropMinPx = crops.minOrNull() ?: 0.0, hull = hullTiming,
        )
        return RawExtraction(
            info, fps, frames, initialRoi, elapsed, detected, startSec,
            decW, decH, if (cropMin == Int.MAX_VALUE) 0 else cropMin, cropMax, lostEpisodes, refound, timing, stoppedAt,
            footTap?.let { Pt(it.x * vw, it.y * vh) },
        )
    }

    /**
     * Parameters van de app: de standaardwaarden uit :core (handmethode, zoals de lab-UI). De cyclusmethode (heup- en kniehoek) is
     * per clip wisselend beter of slechter (J07 beter, J06 veel slechter, zie README), dus geen standaard.
     */
    val PARAMS = DEFAULT_PARAMS
}
