package nl.roeicoach.analysis

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Debug-export van een analyse naar JSON (alleen aangeroepen vanuit een debug-build, zie [nl.roeicoach.gallery.DebugAutoRun]):
 * ruwe landmarks, haal-uitkomst en kwaliteit, om de Android-uitkomst te vergelijken met het lab.
 */
object DebugExport {
    private fun r(x: Double, d: Int = 6): Double = if (x.isNaN() || x.isInfinite()) Double.NaN else Math.round(x * Math.pow(10.0, d.toDouble())) / Math.pow(10.0, d.toDouble())

    fun write(res: AnalysisResult, file: File, analysisMs: Long, context: android.content.Context? = null) {
        val o = JSONObject()
        o.put("format", "roei-coach-android-export-1")
        o.put("fileName", res.fileName)
        o.put(
            "video",
            JSONObject().put("width", res.video.width).put("height", res.video.height).put("rotation", res.video.rotation)
                .put("durationSec", res.video.durationSec).put("mime", res.video.mime).put("fps", res.fps).put("frameCount", res.frames.size),
        )
        o.put("model", PoseRunner.MODEL_NAME)
        context?.let { o.put("analysisInfo", AnalysisInfo.text(it, res)) }
        val t = res.raw.timing
        o.put("timingSplit", JSONObject().put("decodeMs", t.decodeMs).put("cropMs", t.cropMs).put("poseMs", t.poseMs).put("redetectMs", t.redetectMs).put("decoder", t.decoderName ?: JSONObject.NULL).put("hardware", t.decoderHardware ?: JSONObject.NULL).put("torsoMedianPx", t.torsoMedianPx).put("torsoMinPx", t.torsoMinPx).put("cropMedianPx", t.cropMedianPx))
        o.put("method", res.params.strokes.method.id)
        o.put("mode", res.mode.name.lowercase())
        o.put("legModel", res.params.strokes.cycle.legModel.id)
        val ri = res.raw.initialRoi
        o.put("roiInitial", JSONObject().put("x", ri.x).put("y", ri.y).put("w", ri.w).put("h", ri.h))
        o.put(
            "timing",
            JSONObject().put("analysisMs", analysisMs).put("extractMs", res.raw.elapsedMs).put("coreMs", res.coreMs)
                .put("framesWithPerson", res.raw.detectedFrames),
        )
        o.put(
            "tracking",
            JSONObject().put("startSec", res.raw.startSec).put("trackedFraction", res.raw.trackedFraction).put("lostEpisodes", res.raw.lostEpisodes)
                .put("refound", res.raw.refound).put("stoppedAtSec", res.raw.stoppedAtSec ?: JSONObject.NULL).put("decodedWidth", res.raw.decodedWidth).put("decodedHeight", res.raw.decodedHeight)
                .put("cropSourceMinPx", res.raw.cropSourceMinPx).put("cropSourceMaxPx", res.raw.cropSourceMaxPx),
        )
        res.track?.let { o.put("track", JSONObject().put("side", it.side.id).put("direction", it.direction).put("directionConfidence", it.directionConfidence)) }
        o.put("boatSource", res.boatSource?.id ?: JSONObject.NULL)
        fun events(l: List<nl.roeicoach.core.StrokeEvent>) = JSONArray().also { a -> l.forEach { a.put(JSONObject().put("t", it.timeSec).put("v", if (it.value.isNaN()) JSONObject.NULL else it.value)) } }
        o.put("catches", events(res.strokes.catches))
        o.put("finishes", events(res.strokes.finishes))
        val st = JSONArray()
        res.strokeList.forEachIndexed { i, s ->
            val q = res.assessed?.profiles?.getOrNull(i)?.quality
            st.put(
                JSONObject().put("index", s.index).put("catch", s.catchTimeSec).put("finish", s.finishTimeSec).put("next", s.nextCatchTimeSec)
                    .put("spm", s.spm).put("rollingSpm", s.rollingSpm).put("spmRobust", s.spmRobust).put("tempoEstimated", s.tempoEstimated).put("rollingSpmRobust", s.rollingSpmRobust)
                    .put("reliable", q?.reliable ?: JSONObject.NULL).put("qualitySource", q?.source?.id ?: JSONObject.NULL)
                    .put("checks", JSONArray(q?.checks ?: emptyList<String>())).put("hullChecks", JSONArray(q?.hullChecks ?: emptyList<String>()))
                    .put("legsUncertain", q?.legs?.uncertain ?: JSONObject.NULL),
            )
        }
        o.put("strokes", st)
        // ruwe landmarks van persoon 0: [x, y, visibility] per punt, plat; leeg = geen persoon
        val fr = JSONArray()
        for (f in res.raw.frames) {
            val p = f.persons.firstOrNull()
            val a = JSONArray()
            p?.forEach { a.put(r(it.x)); a.put(r(it.y)); a.put(r(it.v, 4)) }
            val roi = f.rois?.firstOrNull()?.roi
            fun bs(b: nl.roeicoach.core.BoatSample?) = if (b == null) JSONObject.NULL else JSONArray(listOf(r(b.tx, 2), r(b.ty, 2), if (b.ok) 1 else 0, b.inliers))
            fr.put(
                JSONObject().put("b", bs(f.boat)).put("tp", bs(f.tap)).put("i", f.index).put("t", f.timeSec).put("p", a)
                    .put("roi", if (roi != null) JSONArray(listOf(r(roi.x), r(roi.y), r(roi.w), r(roi.h))) else JSONObject.NULL),
            )
        }
        res.legs?.let { lm ->
            fun pts(a: Array<nl.roeicoach.core.Pt?>) = JSONArray().also { j -> a.forEach { q -> j.put(if (q == null) JSONObject.NULL else JSONArray(listOf(r(q.x, 2), r(q.y, 2)))) } }
            // het getekende been (displayLeg uit :core) per frame: [kneeX, kneeY, footX, footY] in beeldpixels, of null (terugval op gemeten)
            val idx = nl.roeicoach.core.sideIndices(res.track!!.side)
            val drawn = JSONArray()
            for ((i, f) in res.frames.withIndex()) {
                val p = f.persons.firstOrNull()?.smoothed
                val dl = if (p == null) null else nl.roeicoach.core.displayLeg(
                    lm, i, nl.roeicoach.core.Pt(p[idx.hip].x * res.video.width, p[idx.hip].y * res.video.height), res.track!!.direction, f.timeSec,
                )
                drawn.put(if (dl == null) JSONObject.NULL else JSONArray(listOf(r(dl.knee.x, 2), r(dl.knee.y, 2), r(dl.foot.x, 2), r(dl.foot.y, 2))))
            }
            o.put("legsDrawn", drawn)
            // gladgestreken heup (pixels) per frame: het been wordt vanaf deze heup getekend (de ruwe landmarks in "frames" zijn niet gladgestreken)
            val hips = JSONArray()
            for (f in res.frames) {
                val p = f.persons.firstOrNull()?.smoothed
                hips.put(if (p == null) JSONObject.NULL else JSONArray(listOf(r(p[idx.hip].x * res.video.width, 2), r(p[idx.hip].y * res.video.height, 2))))
            }
            o.put("hipSmoothed", hips)
            o.put("legs", JSONObject().put("torsoPx", lm.torsoPx).put("thighT", lm.thighT ?: JSONObject.NULL).put("shankT", lm.shankT ?: JSONObject.NULL)
                .put("clampedFraction", lm.clampedFraction).put("knee", pts(lm.knee)).put("foot", pts(lm.foot)))
        }
        o.put("frames", fr)
        file.parentFile?.mkdirs()
        file.writeText(o.toString())
    }
}
