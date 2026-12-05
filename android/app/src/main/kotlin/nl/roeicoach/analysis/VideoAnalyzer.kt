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
import nl.roeicoach.core.VideoSize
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
    /** Het bootpunt is door de app zelf gezaaid (geen tik van de coach); `footTapPx` is dan de plek van de eerste zaaiing. */
    val footAuto: Boolean = false,
    /** Aantal herzaaiingen van het automatische bootpunt na de eerste. */
    val autoReseeds: Int = 0,
    /** Bronnaam en confidence-schaal van het bootkader van het bootpunt in :core (zie `buildBoatFrame`); bij een echte tik de standaard. */
    val tapLabel: String? = null,
    val tapScale: Double = 1.0,
) {
    val trackedFraction: Double get() = if (frames.isEmpty()) 0.0 else detectedFrames.toDouble() / frames.size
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
    const val LONG_SIDE_PX = PersonFollower.LONG_SIDE_PX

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
        /** Automatisch bootpunt (zie [AutoFoot]): zaait na de eerste halen zelf een puntvolger; wordt alleen gebruikt zonder getikt punt. */
        autoFoot: Boolean = false,
        hullStride: HullStep.Stride = HullStep.Stride.Every,
        onProgress: (done: Int, total: Int) -> Unit,
    ): RawExtraction {
        val decoder = VideoDecoder(context, uri)
        val info = decoder.probe()
        val first = FrameRaster.firstIndexAtOrAfter(startSec, fps)
        val total = maxOf(0, FrameRaster.frameCount(info.durationSec, fps) - first)
        val vw = info.width.toDouble()
        val vh = info.height.toDouble()
        val hullStep = if (hullTracking) HullStep(info.width, info.height, info.rotation, footTap) else null
        hullStep?.stride = hullStride
        val auto = if (autoFoot && hullStep != null && footTap == null) AutoFoot(info.width, info.height, hullStep) else null
        val frames = ArrayList<RawFrame>(total)
        val started = SystemClock.elapsedRealtime()
        var decW = 0
        var decH = 0
        var follower: PersonFollower? = null
        var delegateUsed = "CPU"
        try {
            PersonFollower(context, vw, vh, info.rotation, fps, initialRoi, preferGpu, PoseModel.analysis).use { f ->
                follower = f
                delegateUsed = f.delegateUsed
                try {
                    decoder.decodeRaster(fps, startSec) { i, pts, frame ->
                        currentCoroutineContext().ensureActive()
                        decW = frame.width; decH = frame.height
                        // tijdstempel in ms op het nominale raster, strikt oplopend (vereist door MediaPipe in VIDEO-modus)
                        val step = f.process(frame, pts, (FrameRaster.nominalTimeSec(i, fps) * 1000).roundToLong())
                        if (step.stopped) throw LostTooLong()
                        // pixelstap: romp en getikt bootpunt, met de pose van dit beeld als hint (heup, romplengte, lichaamsomlijning)
                        val hs = hullStep?.step(frame, hintFromPose(step.chosen, vw, vh, pts))
                        hs?.fillPrev?.let { fp -> frames.lastIndex.takeIf { it >= 0 }?.let { k -> val p = frames[k]; frames[k] = RawFrame(p.index, p.timeSec, p.persons, p.rois, fp, p.tap) } }
                        frames.add(RawFrame(i, pts, listOfNotNull(step.chosen), listOf(PersonRoi(0, step.usedRoi)), hs?.boat, hs?.tap))
                        auto?.onFrame(frames, VideoSize(vw, vh), PARAMS)
                        onProgress(frames.size, total)
                    }
                } catch (_: LostTooLong) {
                }
            }
        } finally {
            // PersonFollower sluit zichzelf via use
        }
        val f = follower!!
        val elapsed = SystemClock.elapsedRealtime() - started
        fun med(a: List<Double>) = if (a.isEmpty()) 0.0 else a.sorted()[a.size / 2]
        val hullTiming = hullStep?.timing
        val timing = Timing(
            decodeMs = maxOf(0L, elapsed - (f.cropNs + f.poseNs + f.redetectNs + (hullTiming?.let { it.hullNs + it.tapNs } ?: 0L)) / 1_000_000), cropMs = f.cropNs / 1_000_000, poseMs = f.poseNs / 1_000_000,
            redetectMs = f.redetectNs / 1_000_000, decoderName = decoder.decoderName, decoderHardware = decoder.decoderHardware,
            softwareFallback = decoder.softwareFallback, delegate = delegateUsed, torsoMedianPx = med(f.torsos), torsoMinPx = f.torsos.minOrNull() ?: 0.0,
            cropMedianPx = med(f.crops), cropMinPx = f.crops.minOrNull() ?: 0.0, hull = hullTiming,
        )
        return RawExtraction(
            info, fps, frames, initialRoi, elapsed, f.detected, startSec,
            decW, decH, if (f.cropMin == Int.MAX_VALUE) 0 else f.cropMin, f.cropMax, f.lostEpisodes, f.refound, timing, f.stoppedAt,
            footTap?.let { Pt(it.x * vw, it.y * vh) } ?: hullStep?.autoSeedPx,
            footAuto = footTap == null && hullStep?.autoSeedPx != null,
            autoReseeds = hullStep?.reseeds ?: 0,
            tapLabel = if (footTap == null && hullStep?.autoSeedPx != null) "tap-auto" else null,
            tapScale = if (footTap == null && hullStep?.autoSeedPx != null) AutoFoot.AUTO_CONFIDENCE_SCALE else 1.0,
        )
    }

    /**
     * Parameters van de app: de standaardwaarden uit :core (handmethode, zoals de lab-UI). De cyclusmethode (heup- en kniehoek) is
     * per clip wisselend beter of slechter (J07 beter, J06 veel slechter, zie README), dus geen standaard.
     */
    val PARAMS = DEFAULT_PARAMS
}
