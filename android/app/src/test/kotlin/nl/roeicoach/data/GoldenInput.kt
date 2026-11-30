package nl.roeicoach.data

import nl.roeicoach.analysis.RawExtraction
import nl.roeicoach.analysis.Timing
import nl.roeicoach.core.BoatSample
import nl.roeicoach.core.Landmark
import nl.roeicoach.core.RawFrame
import nl.roeicoach.core.Roi
import nl.roeicoach.video.VideoInfo
import org.json.JSONArray
import org.json.JSONObject

/** Ruwe landmarks van een golden-clip (uit :core) als `RawExtraction`, voor de opslagtests. */
object GoldenInput {
    fun raw(clip: String): RawExtraction {
        val text = GoldenInput::class.java.getResourceAsStream("/golden/$clip.json")!!.use { it.readBytes().toString(Charsets.UTF_8) }
        val doc = JSONObject(text)
        val v = doc.getJSONObject("video")
        val frames = ArrayList<RawFrame>()
        val fa = doc.getJSONObject("input").getJSONArray("frames")
        for (k in 0 until fa.length()) {
            val f = fa.getJSONObject(k)
            val persons = f.getJSONArray("persons")
            val poses = (0 until persons.length()).map { pi ->
                val a = persons.getJSONArray(pi)
                List(a.length() / 3) { j -> Landmark(a.getDouble(3 * j), a.getDouble(3 * j + 1), 0.0, a.getDouble(3 * j + 2)) }
            }
            val b = f.optJSONArray("boat")
            fun sample(a: JSONArray?) = a?.let { BoatSample(it.getDouble(0), it.getDouble(1), it.getInt(2) == 1, it.getInt(3)) }
            frames.add(RawFrame(f.getInt("i"), f.getDouble("t"), poses, null, sample(b), null))
        }
        val vi = VideoInfo(v.getInt("width"), v.getInt("height"), 0, frames.last().timeSec, "video/avc", v.getDouble("fps"))
        val timing = Timing(0, 0, 0, 0, null, null, false, "CPU", 60.0, 50.0, 0.0, 0.0)
        return RawExtraction(vi, v.getDouble("fps"), frames, Roi(0.4, 0.4, 0.15, 0.2), 1234, frames.size, 0.0, vi.width, vi.height, 0, 0, 0, 0, timing, null)
    }
}
