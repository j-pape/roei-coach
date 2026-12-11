package nl.roeicoach.drone

import nl.roeicoach.core.drone.BoatPose
import nl.roeicoach.core.drone.DroneAnalyzer
import nl.roeicoach.core.drone.DroneConfig
import nl.roeicoach.core.drone.DroneCycles
import nl.roeicoach.core.drone.OarSide
import nl.roeicoach.core.drone.OarTrack
import nl.roeicoach.core.drone.Rig
import nl.roeicoach.core.drone.RigModel
import nl.roeicoach.video.VideoInfo
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlin.math.max
import kotlin.math.min

/**
 * The per-frame measurements of a drone analysis as compressed JSON (`drone.json.gz`) next to the database, like `raw.json.gz` for ordinary sessions:
 * hull per frame (position, axis, length, contrast), the measured oar angle per frame and the raw scores. Reopening reads this file and only runs the
 * calculation core (`DroneAnalyzer.summarize`: strokes, SPM, precheck); the video does not need to be decoded again. Format `roei-coach-drone`, schemaVersion 1.
 * Rounding: position 2 decimals (px), axis 5, length/width 2, quality 3, contrast 2; angles are whole degrees; score 2 decimals, blade 1.
 */
object DroneStore {
    const val FORMAT = "roei-coach-drone"
    const val SCHEMA = 1
    const val FILE = "drone.json.gz"

    private fun r(x: Double, d: Int): Double { val p = Math.pow(10.0, d.toDouble()); return Math.round(x * p) / p }

    fun write(file: File, o: DroneOutcome) {
        file.parentFile?.mkdirs()
        val res = o.result
        val j = JSONObject()
        j.put("format", FORMAT).put("schemaVersion", SCHEMA)
        j.put("video", JSONObject().put("width", o.video.width).put("height", o.video.height).put("rotation", o.video.rotation).put("durationSec", o.video.durationSec).put("mime", o.video.mime).put("frameRateHint", o.video.frameRateHint))
        j.put("fileName", o.fileName).put("fps", res.fps).put("startSec", o.startSec).put("preset", o.preset).put("tapU", o.tapU).put("tapV", o.tapV)
        j.put("rasterW", o.rasterW).put("rasterH", o.rasterH).put("elapsedMs", o.elapsedMs).put("hullLen", res.refLengthPx)
        val g = res.rig
        j.put("rig", JSONObject().put("sigma", g.sigma).put("seats", g.seats).put("rig", g.rig.name).put("v0", g.v0).put("pitch", g.pitch).put("puStarboard", g.puStarboard).put("puPort", g.puPort).put("bowSide", g.bowSide.name))
        j.put("warnings", JSONArray(res.warnings))
        val poses = JSONArray()
        for (p in res.poses) { poses.put(r(p.cx, 2)); poses.put(r(p.cy, 2)); poses.put(r(p.axisRad, 5)); poses.put(r(p.lengthPx, 2)); poses.put(r(p.widthPx, 2)); poses.put(r(p.quality, 3)); poses.put(r(p.contrast, 2)) }
        j.put("poses", poses)
        j.put("valid", String(CharArray(res.valid.size) { if (res.valid[it]) '1' else '0' }))
        val oars = JSONArray()
        for (t in res.oars) {
            oars.put(
                JSONObject().put("seat", t.seat).put("side", t.side.name).put("pivotU", t.pivotU).put("pivotV", t.pivotV)
                    .put("angle", JSONArray().also { a -> t.angleDeg.forEach { v -> if (v.isNaN()) a.put(JSONObject.NULL) else a.put(v.toInt()) } })
                    .put("score", JSONArray().also { a -> t.score.forEach { v -> a.put(r(v, 2)) } })
                    .put("blade", JSONArray().also { a -> t.blade.forEach { v -> a.put(r(v, 1)) } }),
            )
        }
        j.put("oars", oars)
        val tmp = File(file.parentFile, file.name + ".tmp")
        GZIPOutputStream(tmp.outputStream().buffered(1 shl 16)).use { it.write(j.toString().toByteArray(Charsets.UTF_8)) }
        if (!tmp.renameTo(file)) { tmp.copyTo(file, overwrite = true); tmp.delete() }
    }

    fun read(file: File): DroneOutcome {
        val t0 = android.os.SystemClock.elapsedRealtime()
        val text = GZIPInputStream(file.inputStream().buffered(1 shl 16)).use { it.readBytes().toString(Charsets.UTF_8) }
        val t1 = android.os.SystemClock.elapsedRealtime()
        val j = JSONObject(text)
        require(j.getString("format") == FORMAT) { "geen drone-bestand" }
        val v = j.getJSONObject("video")
        val video = VideoInfo(v.getInt("width"), v.getInt("height"), v.getInt("rotation"), v.getDouble("durationSec"), v.getString("mime"), v.getDouble("frameRateHint"))
        val fps = j.getDouble("fps")
        val preset = j.getString("preset")
        val cfg = DroneConfig.PRESETS[preset] ?: error("onbekende bootsoort $preset")
        val gj = j.getJSONObject("rig")
        val rig = RigModel(gj.getDouble("sigma"), gj.getInt("seats"), Rig.valueOf(gj.getString("rig")), gj.getDouble("v0"), gj.getDouble("pitch"), gj.getDouble("puStarboard"), gj.getDouble("puPort"), OarSide.valueOf(gj.getString("bowSide")))
        val pa = j.getJSONArray("poses")
        val n = pa.length() / 7
        val poses = List(n) { i -> BoatPose(pa.getDouble(7 * i), pa.getDouble(7 * i + 1), pa.getDouble(7 * i + 2), pa.getDouble(7 * i + 3), pa.getDouble(7 * i + 4), pa.getDouble(7 * i + 5), pa.getDouble(7 * i + 6)) }
        val vs = j.getString("valid")
        val valid = BooleanArray(n) { vs[it] == '1' }
        val times = DoubleArray(n) { it / fps }
        val oa = j.getJSONArray("oars")
        val oars = List(oa.length()) { k ->
            val o = oa.getJSONObject(k)
            val an = o.getJSONArray("angle")
            val angle = DoubleArray(n) { if (an.isNull(it)) Double.NaN else an.getDouble(it) }
            val sc = o.getJSONArray("score")
            val bl = o.getJSONArray("blade")
            OarTrack(o.getInt("seat"), OarSide.valueOf(o.getString("side")), o.getDouble("pivotU"), o.getDouble("pivotV"), angle, DoubleArray(n) { sc.getDouble(it) }, DoubleArray(n) { bl.getDouble(it) }, DroneCycles.detectStrokes(times, angle))
        }
        val t2 = android.os.SystemClock.elapsedRealtime()
        val warnings = j.getJSONArray("warnings").let { w -> List(w.length()) { w.getString(it) } }
        val hullLen = j.getDouble("hullLen")
        val validShare = valid.count { it }.toDouble() / max(1, n)
        val result = DroneAnalyzer(cfg).summarize(fps, times, rig, hullLen, poses, valid, oars, warnings, validShare) { i -> max(0.3, min(3.0, poses[i].lengthPx / hullLen)) }
        android.util.Log.i("RoeiCoach", "DRONE_READ gunzip=${t1 - t0}ms json=${t2 - t1}ms")
        return DroneOutcome(result, video, j.getString("fileName"), j.getDouble("startSec"), preset, j.getDouble("tapU"), j.getDouble("tapV"), j.getInt("rasterW"), j.getInt("rasterH"), j.getLong("elapsedMs"))
    }
}
