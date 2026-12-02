package nl.roeicoach.live

import android.util.JsonReader
import android.util.JsonToken
import android.util.JsonWriter
import nl.roeicoach.analysis.RawExtraction
import nl.roeicoach.core.BoatSample
import nl.roeicoach.core.Landmark
import nl.roeicoach.core.PersonRoi
import nl.roeicoach.core.Pt
import nl.roeicoach.core.RawFrame
import nl.roeicoach.core.Roi
import nl.roeicoach.core.Stroke
import java.io.BufferedWriter
import java.io.File
import java.io.FileReader
import java.io.FileWriter

/**
 * Klokgegevens (sidecar schemaVersion 2): absolute cameratijdstempel (ns) van het eerste beeld in het zijspoor (videotijd 0), de bron van de camerastempels
 * (`REALTIME` of `UNKNOWN`, SENSOR_INFO_TIMESTAMP_SOURCE) en een referentiepaar (`elapsedRealtimeNanos`, `System.nanoTime`) genomen bij het starten van de opname.
 * Zie `nl.roeicoach.core.erg.ErgClock` voor de mapping naar de telefoonklok van het erg-log.
 */
class SidecarClock(val frame0CameraNs: Long, val timestampSource: String, val refElapsedRealtimeNs: Long, val refNanoTimeNs: Long) {
    fun mapping() = nl.roeicoach.core.erg.ErgClock.phoneVideoMap(frame0CameraNs, nl.roeicoach.core.erg.ErgClock.sourceOf(timestampSource), refElapsedRealtimeNs, refNanoTimeNs)
}

/** Eén GPS-punt in het zijspoor: tijd (s) vanaf het begin van de opname, positie, snelheid (m/s) en nauwkeurigheid (m). */
class GpsPoint(val t: Double, val lat: Double, val lon: Double, val speedMps: Double?, val accuracyM: Double?)

/**
 * Zijspoor-bestand bij een live-opname (`<videonaam>.roei.json`), in een eigen formaat dat het keypoints-schema (docs/keypoints-schema.md) volgt waar
 * dat past: per beeld de ruwe landmarks (`p`: x, y, zichtbaarheid plat, genormaliseerd in het getoonde beeld, zoals in de debug-export), de
 * romp-meting (`b`) en de bootpunt-meting (`tp`) als `[tx, ty, ok, inliers]`, het volgkader (`roi`). Daarnaast de halen zoals de coach ze live zag
 * (`strokes`), de GPS-reeks, de bootreferentie, de tikpunten en de app-versie. Tijden in seconden vanaf het eerste videobeeld.
 * Het wordt tijdens de opname beeld voor beeld weggeschreven (geen geheugengroei bij lange opnames).
 */
class SidecarWriter(private val file: File) {
    private val out: BufferedWriter = BufferedWriter(FileWriter(file.also { it.parentFile?.mkdirs() }), 1 shl 16)
    private val w = JsonWriter(out)
    private var t0: Double? = null
    private var frames = 0
    private var closed = false

    class Header(
        val appName: String, val appVersion: String, val appBuild: String, val device: String, val androidVersion: String,
        val videoFileName: String, val width: Int, val height: Int, val rotation: Int, val fps: Double,
        val rowerTap: Pt?, val rowerTapAtSec: Double?, val delegate: String,
        /** Met klokgegevens wordt het bestand schemaVersion 2; zonder blijft het 1 (replay, bench). */
        val clock: SidecarClock? = null,
    )

    init {
        file.parentFile?.mkdirs()
    }

    fun begin(h: Header) {
        synchronized(this) {
        w.beginObject()
        w.name("format").value("roei-coach-live-sidecar")
        w.name("schemaVersion").value(if (h.clock != null) 2 else 1)
        w.name("app").beginObject().name("name").value(h.appName).name("version").value(h.appVersion).name("build").value(h.appBuild).endObject()
        w.name("device").value(h.device).name("android").value(h.androidVersion)
        w.name("video").beginObject().name("fileName").value(h.videoFileName).name("width").value(h.width).name("height").value(h.height)
            .name("rotation").value(h.rotation).name("analysisFps").value(h.fps).name("cameraView").value("side").endObject()
        h.clock?.let { c ->
            w.name("clock").beginObject().name("frame0CameraNs").value(c.frame0CameraNs).name("timestampSource").value(c.timestampSource)
                .name("refElapsedRealtimeNs").value(c.refElapsedRealtimeNs).name("refNanoTimeNs").value(c.refNanoTimeNs).endObject()
        }
        w.name("model").value("pose_landmarker_full").name("delegate").value(h.delegate)
        w.name("rowerTap")
        if (h.rowerTap == null) w.nullValue() else w.beginObject().name("x").value(h.rowerTap.x).name("y").value(h.rowerTap.y).name("atSec").value(h.rowerTapAtSec ?: 0.0).endObject()
        w.name("frames").beginArray()
    }
    }

    /** Eén beeld. Het eerste beeld legt de tijdnul vast. */
    fun addFrame(f: RawFrame) {
        synchronized(this) {
        if (closed) return@synchronized
        val t = f.timeSec - (t0 ?: f.timeSec.also { t0 = it })
        w.beginObject()
        w.name("i").value(frames++)
        w.name("t").value(r(t, 4))
        w.name("p")
        val p = f.persons.firstOrNull()
        if (p == null) { w.beginArray().endArray() } else {
            w.beginArray()
            for (l in p) { w.value(r(l.x, 4)); w.value(r(l.y, 4)); w.value(r(l.v, 2)) }
            w.endArray()
        }
        sample("b", f.boat); sample("tp", f.tap)
        f.rois?.firstOrNull()?.roi?.let { w.name("roi").beginArray().value(r(it.x, 4)).value(r(it.y, 4)).value(r(it.w, 4)).value(r(it.h, 4)).endArray() }
        w.endObject()
    }
    }

    private fun sample(name: String, b: BoatSample?) {
        if (b == null) return
        w.name(name).beginArray().value(r(b.tx, 2)).value(r(b.ty, 2)).value(if (b.ok) 1 else 0).value(b.inliers).endArray()
    }

    /** Tijd (s, in de tijdbasis van de frames) van het eerste weggeschreven beeld. */
    val zeroTime: Double? get() = t0

    class Footer(
        val strokes: List<Stroke>, val gps: List<GpsPoint>, val bootSource: String?, val footMode: String, val footSeedPx: Pt?, val footReseeds: Int,
        val durationSec: Double, val analysisInfo: String, val stats: Map<String, Double>, val device: List<DeviceSample> = emptyList(),
    )

    fun finish(f: Footer) {
        synchronized(this) {
        if (closed) return@synchronized
        closed = true
        w.endArray()
        val zero = t0 ?: 0.0
        w.name("durationSec").value(r(f.durationSec, 3))
        w.name("strokes").beginArray()
        for (s in f.strokes) {
            w.beginObject().name("catch").value(r(s.catchTimeSec - zero, 3)).name("finish").value(r(s.finishTimeSec - zero, 3)).name("next").value(r(s.nextCatchTimeSec - zero, 3))
                .name("spm").value(r(s.spmRobust, 1)).name("rollingSpm").value(r(s.rollingSpmRobust, 1)).name("tempoEstimated").value(s.tempoEstimated).endObject()
        }
        w.endArray()
        w.name("gps").beginArray()
        for (g in f.gps) {
            w.beginObject().name("t").value(r(g.t, 2)).name("lat").value(g.lat).name("lon").value(g.lon)
            w.name("speed"); if (g.speedMps == null) w.nullValue() else w.value(r(g.speedMps, 2))
            w.name("acc"); if (g.accuracyM == null) w.nullValue() else w.value(r(g.accuracyM, 1))
            w.endObject()
        }
        w.endArray()
        w.name("boatReference").beginObject().name("source").value(f.bootSource).name("footTap").value(f.footMode)
        w.name("footSeed"); if (f.footSeedPx == null) w.nullValue() else w.beginArray().value(r(f.footSeedPx.x, 1)).value(r(f.footSeedPx.y, 1)).endArray()
        w.name("footReseeds").value(f.footReseeds).endObject()
        w.name("stats").beginObject(); for ((k, v) in f.stats) w.name(k).value(r(v, 2)); w.endObject()
        w.name("device").beginArray()
        for (d in f.device) {
            w.beginObject().name("t").value(r(d.tSec, 1)).name("batteryPct").value(d.batteryPct).name("chargeUah").value(d.chargeUah)
            w.name("currentMa"); if (d.currentMa == null) w.nullValue() else w.value(r(d.currentMa, 1))
            w.name("thermalStatus").value(d.thermalStatus)
            w.name("thermalHeadroom"); if (d.thermalHeadroom == null) w.nullValue() else w.value(r(d.thermalHeadroom.toDouble(), 2))
            w.endObject()
        }
        w.endArray()
        w.name("analysisInfo").value(f.analysisInfo)
        w.endObject()
        w.close()
    }
    }

    fun abort() {
        synchronized(this) { if (!closed) { closed = true; runCatching { w.close() }; file.delete() } }
    }

    val frameCount: Int get() = frames

    private fun r(x: Double, d: Int): Double { val m = Math.pow(10.0, d.toDouble()); return Math.round(x * m) / m }
}

/** Gelezen zijspoor: ruwe beelden en GPS, genoeg om de analyse te laden zonder de beelden opnieuw door het model te halen. */
class SidecarData(
    val width: Int, val height: Int, val rotation: Int, val durationSec: Double,
    val frames: List<RawFrame>, val gps: List<GpsPoint>, val strokes: List<Stroke>,
    val appVersion: String, val footMode: String, val footSeedPx: Pt?, val rowerTap: Pt?, val schemaVersion: Int,
    /** Alleen in schemaVersion 2; null bij oudere bestanden. */
    val clock: SidecarClock? = null,
)

object SidecarReader {
    /** Alleen GPS, halen en kopgegevens (de beelden worden overgeslagen: snel, ook voor lange opnames). */
    fun readGpsOnly(file: File): SidecarData = read(file, skipFrames = true)

    fun read(file: File, skipFrames: Boolean = false): SidecarData {
        JsonReader(FileReader(file).buffered()).use { r ->
            var width = 0; var height = 0; var rotation = 0; var duration = 0.0; var appVersion = ""; var footMode = "none"; var seed: Pt? = null; var tap: Pt? = null; var ver = 0; var clock: SidecarClock? = null
            val frames = ArrayList<RawFrame>(); val gps = ArrayList<GpsPoint>(); val strokes = ArrayList<Stroke>()
            r.beginObject()
            while (r.hasNext()) {
                when (r.nextName()) {
                    "schemaVersion" -> ver = r.nextInt()
                    "app" -> { r.beginObject(); while (r.hasNext()) { if (r.nextName() == "version") appVersion = r.nextString() else r.skipValue() }; r.endObject() }
                    "video" -> {
                        r.beginObject()
                        while (r.hasNext()) when (r.nextName()) { "width" -> width = r.nextInt(); "height" -> height = r.nextInt(); "rotation" -> rotation = r.nextInt(); else -> r.skipValue() }
                        r.endObject()
                    }
                    "clock" -> {
                        var f0 = 0L; var src = "UNKNOWN"; var re = 0L; var rn = 0L
                        r.beginObject()
                        while (r.hasNext()) when (r.nextName()) {
                            "frame0CameraNs" -> f0 = r.nextLong(); "timestampSource" -> src = r.nextString(); "refElapsedRealtimeNs" -> re = r.nextLong(); "refNanoTimeNs" -> rn = r.nextLong()
                            else -> r.skipValue()
                        }
                        r.endObject()
                        clock = SidecarClock(f0, src, re, rn)
                    }
                    "durationSec" -> duration = r.nextDouble()
                    "rowerTap" -> if (r.peek() == JsonToken.NULL) r.nextNull() else {
                        var x = 0.0; var y = 0.0
                        r.beginObject(); while (r.hasNext()) when (r.nextName()) { "x" -> x = r.nextDouble(); "y" -> y = r.nextDouble(); else -> r.skipValue() }; r.endObject()
                        tap = Pt(x, y)
                    }
                    "frames" -> if (skipFrames) r.skipValue() else { r.beginArray(); while (r.hasNext()) frames.add(readFrame(r)); r.endArray() }
                    "gps" -> {
                        r.beginArray()
                        while (r.hasNext()) {
                            var t = 0.0; var la = 0.0; var lo = 0.0; var sp: Double? = null; var ac: Double? = null
                            r.beginObject()
                            while (r.hasNext()) when (r.nextName()) {
                                "t" -> t = r.nextDouble(); "lat" -> la = r.nextDouble(); "lon" -> lo = r.nextDouble()
                                "speed" -> if (r.peek() == JsonToken.NULL) r.nextNull() else sp = r.nextDouble()
                                "acc" -> if (r.peek() == JsonToken.NULL) r.nextNull() else ac = r.nextDouble()
                                else -> r.skipValue()
                            }
                            r.endObject()
                            gps.add(GpsPoint(t, la, lo, sp, ac))
                        }
                        r.endArray()
                    }
                    "strokes" -> {
                        r.beginArray()
                        while (r.hasNext()) {
                            var c = 0.0; var f = 0.0; var n = 0.0; var spm = 0.0; var rs = 0.0; var est = false
                            r.beginObject()
                            while (r.hasNext()) when (r.nextName()) {
                                "catch" -> c = r.nextDouble(); "finish" -> f = r.nextDouble(); "next" -> n = r.nextDouble()
                                "spm" -> spm = r.nextDouble(); "rollingSpm" -> rs = r.nextDouble(); "tempoEstimated" -> est = r.nextBoolean()
                                else -> r.skipValue()
                            }
                            r.endObject()
                            strokes.add(Stroke(strokes.size, c, f, n, n - c, f - c, n - f, spm, rs, spm, est, rs))
                        }
                        r.endArray()
                    }
                    "boatReference" -> {
                        r.beginObject()
                        while (r.hasNext()) when (r.nextName()) {
                            "footTap" -> footMode = r.nextString()
                            "footSeed" -> if (r.peek() == JsonToken.NULL) r.nextNull() else { r.beginArray(); val x = r.nextDouble(); val y = r.nextDouble(); r.endArray(); seed = Pt(x, y) }
                            else -> r.skipValue()
                        }
                        r.endObject()
                    }
                    else -> r.skipValue()
                }
            }
            r.endObject()
            return SidecarData(width, height, rotation, duration, frames, gps, strokes, appVersion, footMode, seed, tap, ver, clock)
        }
    }

    private fun readSample(r: JsonReader): BoatSample {
        r.beginArray(); val tx = r.nextDouble(); val ty = r.nextDouble(); val ok = r.nextInt() == 1; val inl = r.nextInt(); r.endArray()
        return BoatSample(tx, ty, ok, inl)
    }

    private fun readFrame(r: JsonReader): RawFrame {
        var i = 0; var t = 0.0; var person: List<Landmark>? = null; var b: BoatSample? = null; var tp: BoatSample? = null; var roi: Roi? = null
        r.beginObject()
        while (r.hasNext()) when (r.nextName()) {
            "i" -> i = r.nextInt()
            "t" -> t = r.nextDouble()
            "p" -> {
                val a = ArrayList<Double>(99)
                r.beginArray(); while (r.hasNext()) a.add(r.nextDouble()); r.endArray()
                if (a.size >= 99) person = List(a.size / 3) { k -> Landmark(a[3 * k], a[3 * k + 1], 0.0, a[3 * k + 2]) }
            }
            "b" -> b = readSample(r)
            "tp" -> tp = readSample(r)
            "roi" -> { r.beginArray(); val x = r.nextDouble(); val y = r.nextDouble(); val w = r.nextDouble(); val h = r.nextDouble(); r.endArray(); roi = Roi(x, y, w, h) }
            else -> r.skipValue()
        }
        r.endObject()
        return RawFrame(i, t, listOfNotNull(person), roi?.let { listOf(PersonRoi(0, it)) }, b, tp)
    }
}

/** GPS bij het afspelen van een opname: gladgestreken snelheid (venster [LiveParams.GPS_WINDOW_SEC]) op afspeeltijd `t` uit de GPS-punten van het zijspoor. */
object GpsPlayback {
    fun at(points: List<GpsPoint>, t: Double): GpsReading {
        if (points.isEmpty()) return GpsReading.NONE
        val s = SpeedSmoother()
        for (p in points) {
            if (p.t > t) break
            s.add(GpsFix(p.t, p.speedMps, p.accuracyM, p.lat, p.lon))
        }
        return s.reading(t)
    }
}
