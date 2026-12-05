package nl.roeicoach.analysis

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import nl.roeicoach.core.CrewTrackParams
import nl.roeicoach.core.LM
import nl.roeicoach.core.PersonRoi
import nl.roeicoach.core.Pose
import nl.roeicoach.core.Pt
import nl.roeicoach.core.RawFrame
import nl.roeicoach.core.Roi
import nl.roeicoach.core.SeatRange
import nl.roeicoach.core.VideoSize
import nl.roeicoach.core.hintFromPose
import nl.roeicoach.core.resolveSeatConflicts
import nl.roeicoach.video.FrameRaster
import nl.roeicoach.video.PersonPick
import nl.roeicoach.video.VideoDecoder
import kotlin.math.roundToLong

/** Ruwe uitkomst van het ploeg-volgen: per plaats (0 = slag) een eigen [RawExtraction] met een gedeeld bootkader (romp-volgen draait één keer per boot). */
class CrewRaw(
    val seats: List<RawExtraction>,
    /** Per plaats: aantal beelden waarin de plaats door de ploegregels (volgorde, dezelfde persoon, buiten de slag) is geweigerd. */
    val vetoed: IntArray,
    /** Per plaats: aantal beelden zonder detectie. */
    val missing: IntArray,
    val direction: Int,
    /** Per plaats: kandidaten die het stijve plaatsmodel (buiten de slag) heeft geweigerd. */
    val rejected: IntArray = IntArray(seats.size),
)

/**
 * Beeldverwerking voor een ploeg (fase 5a): per plaats een eigen [PersonFollower] (numPoses = 1, eigen volgkader), één romp-volgen voor de boot (met de
 * pose van de slag als hint), en de ploegregels uit :core (`CrewTrack.kt`): identiteitspoort 1,1 T, stijf plaatsmodel (de heup blijft binnen de slag van de
 * plaats t.o.v. de bootreferentie), en bij twee volgers op dezelfde persoon of een gekruiste volgorde verliest de slechtst passende.
 * Geen enkele plaats breekt de analyse af: een kwijte plaats probeert via de identiteitspoort terug te komen en het gat blijft zichtbaar (beelden zonder persoon).
 */
object CrewAnalyzer {
    /** Traagheid van het gemiddelde van de onderlinge plaatsafstand (per beeld). */
    private const val REL_ALPHA = 0.05

    suspend fun extract(
        context: Context,
        uri: Uri,
        /** Startkaders per plaats; plaats 0 = de slag, daarna richting de boeg. */
        seeds: List<Roi>,
        startSec: Double = 0.0,
        fps: Double = VideoAnalyzer.FPS,
        preferGpu: Boolean = false,
        autoFoot: Boolean = true,
        hullStride: HullStep.Stride = HullStep.Stride.Every,
        onProgress: (done: Int, total: Int) -> Unit,
    ): CrewRaw {
        val decoder = VideoDecoder(context, uri)
        val info = decoder.probe()
        val first = FrameRaster.firstIndexAtOrAfter(startSec, fps)
        val total = maxOf(0, FrameRaster.frameCount(info.durationSec, fps) - first)
        val vw = info.width.toDouble()
        val vh = info.height.toDouble()
        val n = seeds.size
        val direction = if (n > 1 && seeds[0].x + seeds[0].w / 2 < seeds[1].x + seeds[1].w / 2) -1 else 1
        val hullStep = HullStep(info.width, info.height, info.rotation, null)
        hullStep.stride = hullStride
        val auto = if (autoFoot) AutoFoot(info.width, info.height, hullStep) else null
        val frames = List(n) { ArrayList<RawFrame>(total) }
        val ranges = arrayOfNulls<SeatRange>(n)
        val vetoed = IntArray(n)
        val missing = IntArray(n)
        val rejected = IntArray(n)
        // stijf ploegmodel: de afstand van een plaats tot de slag (langs het beeld) blijft binnen de slag; relatief aan de slag omdat het romp-volgen over 10 s tot 100 px driften kan
        var strokeHipNow: Double? = null
        val started = SystemClock.elapsedRealtime()
        var decW = 0
        var decH = 0
        val followers = ArrayList<PersonFollower>()
        // stijf zitplaatsmodel: gemiddelde onderlinge afstand (pixels) van elke plaats t.o.v. elke andere, bijgewerkt in beelden waarin beide gezien zijn; geeft een kwijte plaats een verwachte plek
        val rel = Array(n) { arrayOfNulls<Pt>(n) }
        fun hipPx(p: Pose): Double? {
            val l = p[LM.leftHip]; val r = p[LM.rightHip]
            val ok = listOf(l, r).filter { it.v >= 0.4 }
            return if (ok.isEmpty()) null else ok.sumOf { it.x } / ok.size * vw
        }
        try {
            for (k in 0 until n) {
                val accept: (Pose) -> Boolean = { p ->
                    val r = ranges[k]
                    val h = hipPx(p)
                    val s0 = strokeHipNow
                    val t = nl.roeicoach.core.torsoMeasure(p, 0.4, vw, vh)?.torsoPx
                    (r == null || h == null || t == null || s0 == null || r.inRange(h - s0, t)).also { ok -> if (!ok) rejected[k]++ }
                }
                followers.add(PersonFollower(context, vw, vh, info.rotation, fps, seeds[k], preferGpu, PoseModel.analysis, false, if (n > 1) CrewTrackParams.IDENTITY_GATE_T else null, if (n > 1 && k > 0) accept else null, n > 1, if (k == 0 && n == 1) 60 else Int.MAX_VALUE))
            }
            var stopped = false
            decoder.decodeRaster(fps, startSec) { i, pts, frame ->
                currentCoroutineContext().ensureActive()
                if (stopped) return@decodeRaster
                decW = frame.width; decH = frame.height
                val ts = (FrameRaster.nominalTimeSec(i, fps) * 1000).roundToLong()
                val prev = followers.map { it.lastCentre?.let { c -> Pt(c.x * vw, c.y * vh) } }
                strokeHipNow = null
                for (k in 0 until n) followers[k].hint = if (followers[k].missCount == 0) null else {
                    val ps = (0 until n).filter { j -> j != k && followers[j].missCount == 0 && followers[j].lastCentre != null && rel[k][j] != null }
                        .map { j -> val c = followers[j].lastCentre!!; Pt(c.x * vw + rel[k][j]!!.x, c.y * vh + rel[k][j]!!.y) }
                    if (ps.isEmpty()) null else Pt(ps.sumOf { it.x } / ps.size / vw, ps.sumOf { it.y } / ps.size / vh)
                }
                val steps = ArrayList<PersonFollower.Step>()
                for (k in 0 until n) {
                    val st = followers[k].process(frame, pts, ts)
                    steps.add(st)
                    if (k == 0) strokeHipNow = st.chosen?.let { hipPx(it) }
                }
                if (steps[0].stopped) { stopped = true; return@decodeRaster } // alleen bij één plaats; in een ploeg breekt geen enkele plaats de analyse af
                val centres = steps.map { s -> s.chosen?.let { PersonPick.centre(it, vw, vh) }?.let { Pt(it.x * vw, it.y * vh) } }
                val torso = followers.map { if (it.lastTorsoPxNow > 0) it.lastTorsoPxNow else 60.0 }
                val lost = if (n > 1) resolveSeatConflicts(centres, prev, torso, direction) else BooleanArray(n)
                val hs = hullStep.step(frame, hintFromPose(if (lost[0]) null else steps[0].chosen, vw, vh, pts))
                for (k in 0 until n) {
                    followers[k].commit(steps[k], lost[k])
                    val chosen = if (lost[k]) null else steps[k].chosen
                    if (lost[k] && steps[k].chosen != null) vetoed[k]++
                    if (chosen == null) missing[k]++ else {
                        val h = hipPx(chosen)
                        val s0 = if (lost[0]) null else strokeHipNow
                        if (k > 0 && h != null && s0 != null) { val r = ranges[k]; if (r == null) ranges[k] = SeatRange(h - s0) else r.add(h - s0) }
                    }
                    hs.fillPrev?.let { fp -> frames[k].lastIndex.takeIf { it >= 0 }?.let { j -> val p = frames[k][j]; frames[k][j] = RawFrame(p.index, p.timeSec, p.persons, p.rois, fp, p.tap) } }
                    frames[k].add(RawFrame(i, pts, listOfNotNull(chosen), listOf(PersonRoi(0, steps[k].usedRoi)), hs.boat, if (k == 0) hs.tap else null))
                }
                for (k in 0 until n) for (j in 0 until n) if (j != k && centres[k] != null && centres[j] != null && !lost[k] && !lost[j]) {
                    val d = Pt(centres[k]!!.x - centres[j]!!.x, centres[k]!!.y - centres[j]!!.y)
                    val o = rel[k][j]
                    rel[k][j] = if (o == null) d else Pt(o.x + REL_ALPHA * (d.x - o.x), o.y + REL_ALPHA * (d.y - o.y))
                }
                if (n > 1 && i % 15 == 0) Log.i("RoeiCrew", "t=${"%.1f".format(pts)} " + (0 until n).joinToString(" ") { k -> if (frames[k].last().persons.isEmpty()) "S$k:-(${followers[k].missCount})" else "S$k:ok" })
                auto?.onFrame(frames[0], VideoSize(vw, vh), VideoAnalyzer.PARAMS)
                onProgress(frames[0].size, total)
            }
        } catch (e: Throwable) {
            followers.forEach { runCatching { it.close() } }
            throw e
        }
        val elapsed = SystemClock.elapsedRealtime() - started
        fun med(a: List<Double>) = if (a.isEmpty()) 0.0 else a.sorted()[a.size / 2]
        val hullTiming = hullStep.timing
        val seats = followers.mapIndexed { k, f ->
            val timing = Timing(
                decodeMs = if (k == 0) maxOf(0L, elapsed - followers.sumOf { it.cropNs + it.poseNs + it.redetectNs } / 1_000_000 - (hullTiming.hullNs + hullTiming.tapNs) / 1_000_000) else 0L,
                cropMs = f.cropNs / 1_000_000, poseMs = f.poseNs / 1_000_000, redetectMs = f.redetectNs / 1_000_000, decoderName = decoder.decoderName,
                decoderHardware = decoder.decoderHardware, softwareFallback = decoder.softwareFallback, delegate = f.delegateUsed, torsoMedianPx = med(f.torsos),
                torsoMinPx = f.torsos.minOrNull() ?: 0.0, cropMedianPx = med(f.crops), cropMinPx = f.crops.minOrNull() ?: 0.0, hull = if (k == 0) hullTiming else null,
            )
            RawExtraction(
                info, fps, frames[k], seeds[k], elapsed, f.detected, startSec, decW, decH, if (f.cropMin == Int.MAX_VALUE) 0 else f.cropMin, f.cropMax,
                f.lostEpisodes, f.refound, timing, f.stoppedAt,
                if (k == 0) hullStep.autoSeedPx else null, footAuto = k == 0 && hullStep.autoSeedPx != null, autoReseeds = if (k == 0) hullStep.reseeds else 0,
                tapLabel = if (k == 0 && hullStep.autoSeedPx != null) "tap-auto" else null, tapScale = if (k == 0 && hullStep.autoSeedPx != null) AutoFoot.AUTO_CONFIDENCE_SCALE else 1.0,
            )
        }
        followers.forEach { it.close() }
        return CrewRaw(seats, vetoed, missing, direction, rejected)
    }
}
