package nl.roeicoach.gallery

import android.app.Application
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import nl.roeicoach.analysis.CrewAnalyzer
import nl.roeicoach.analysis.CrewResult
import nl.roeicoach.analysis.VideoAnalyzer
import nl.roeicoach.core.AnalysisMode
import nl.roeicoach.core.Roi
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Debug-run van een ploeganalyse zonder UI (alleen debuggable builds): `--es debug_crew x,y,w,h/x,y,w,h/...` (slag eerst) naast `debug_video`. Schrijft `export/<naam>-crew.json`. */
object CrewDebug {
    private const val TAG = "RoeiCrew"
    private fun r(x: Double, d: Int = 6): Double = if (x.isNaN() || x.isInfinite()) 0.0 else Math.round(x * Math.pow(10.0, d.toDouble())) / Math.pow(10.0, d.toDouble())

    suspend fun run(app: Application, uri: Uri, seeds: List<Roi>, startSec: Double, name: String, offline: Boolean, oar: List<nl.roeicoach.core.OarSide> = emptyList()) {
        val t0 = SystemClock.elapsedRealtime()
        val raw = withContext(Dispatchers.Default) { CrewAnalyzer.extract(app, uri, seeds, startSec) { d, t -> if (d % 100 == 0) Log.i(TAG, "voortgang $d/$t") } }
        val tExtract = SystemClock.elapsedRealtime() - t0
        val c0 = SystemClock.elapsedRealtime()
        val res = withContext(Dispatchers.Default) { CrewResult.compute(uri.lastPathSegment ?: name, raw, VideoAnalyzer.PARAMS, if (offline) AnalysisMode.Offline else AnalysisMode.Live, oar) }
        val tCore = SystemClock.elapsedRealtime() - c0
        val o = JSONObject()
        o.put("format", "roei-coach-crew-export-1").put("direction", raw.direction).put("extractMs", tExtract).put("coreMs", tCore).put("totalMs", tExtract + tCore)
        val v = raw.seats[0].video
        o.put("video", JSONObject().put("width", v.width).put("height", v.height).put("rotation", v.rotation).put("durationSec", v.durationSec))
        o.put("boatMeasured", res.boatMeasured)
        val seats = JSONArray()
        res.seats.forEachIndexed { k, s ->
            val so = JSONObject()
            so.put("seat", k).put("detectedFraction", r(s.detectedFraction)).put("vetoedFrames", s.vetoedFrames).put("missing", raw.missing[k]).put("rejected", raw.rejected[k])
                .put("strokes", s.result.strokeList.size).put("meanSpm", s.meanSpm ?: JSONObject.NULL)
                .put("lostEpisodes", raw.seats[k].lostEpisodes).put("refound", raw.seats[k].refound).put("torsoMedianPx", r(raw.seats[k].timing.torsoMedianPx, 1))
            val fr = JSONArray()
            for (f in raw.seats[k].frames) {
                val a = JSONArray()
                f.persons.firstOrNull()?.forEach { a.put(r(it.x)); a.put(r(it.y)); a.put(r(it.v, 4)) }
                val b = f.boat
                fr.put(JSONObject().put("i", f.index).put("t", f.timeSec).put("p", a).put("b", if (b == null) JSONObject.NULL else JSONArray(listOf(r(b.tx, 2), r(b.ty, 2), if (b.ok) 1 else 0, b.inliers))))
            }
            so.put("frames", fr)
            so.put("cycles", JSONArray().also { a -> s.result.cycles.forEach { c -> a.put(JSONArray(listOf(c.catchSec, c.finishSec, c.nextCatchSec))) } })
            so.put("group", s.group)
            if (!res.isGroupRef(k)) {
                so.put("catch", sum(s.catchSummary)).put("finish", sum(s.finishSummary))
                so.put("perStroke", JSONArray().also { a ->
                    s.strokes.forEach { cs ->
                        a.put(JSONObject().put("paired", cs.paired ?: JSONObject.NULL).put("catchMs", cs.timing.catch.lagSec?.times(1000) ?: JSONObject.NULL).put("finishMs", cs.timing.finish.lagSec?.times(1000) ?: JSONObject.NULL)
                            .put("catchKind", cs.catchStatement.kind.name).put("finishKind", cs.finishStatement.kind.name).put("seatReliable", cs.seatReliable))
                    }
                })
                so.put("verdict", res.verdict(k).name)
                so.put("armsBiased", s.armsBiased).put("oar", s.oar.id)
                so.put("verdictCrew", res.verdict(nl.roeicoach.analysis.CrewReference.Crew, k).name)
                so.put("segments", JSONObject().also { j -> s.segmentSummaries.forEach { (key, v) -> j.put(key, sum(v)) } })
                so.put("segmentStrokes", s.segments.count { it != null })
            }
            seats.put(so)
        }
        o.put("seats", seats)
        o.put("groups", JSONArray().also { a -> res.groups.forEach { g -> a.put(JSONObject().put("oar", g.oar.id).put("seats", JSONArray(g.seats)).put("refSeat", g.refSeat).put("far", g.far).put("hasMedian", g.hasMedian).put("strokes", g.cycles.size)) } })
        o.put("strokeReliable", JSONArray(res.strokeReliable))
        o.put("strokeVerdictCrew", res.verdict(nl.roeicoach.analysis.CrewReference.Crew, 0).name).put("strokeDeviatesFromMedian", res.strokeDeviatesFromMedian)
        o.put("strokeIsOutlier", res.strokeIsOutlier)
        val f = File(app.getExternalFilesDir(null), "export/$name-crew.json")
        withContext(Dispatchers.IO) { f.parentFile?.mkdirs(); f.writeText(o.toString()) }
        Log.i(TAG, "CREW_DONE seats=${res.seats.size} extractMs=$tExtract coreMs=$tCore file=${f.absolutePath}")
    }

    private fun sum(s: nl.roeicoach.core.CrewSessionSummary?): Any = if (s == null) JSONObject.NULL else
        JSONObject().put("n", s.n).put("medianMs", s.medianMs ?: JSONObject.NULL).put("kind", s.kind.name).put("sdMs", s.sdMs ?: JSONObject.NULL).put("ciLo", s.ci?.lo ?: JSONObject.NULL).put("ciHi", s.ci?.hi ?: JSONObject.NULL)
}
