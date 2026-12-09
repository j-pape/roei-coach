package nl.roeicoach.data

import android.util.JsonReader
import android.util.JsonToken
import android.util.JsonWriter
import nl.roeicoach.analysis.RawExtraction
import nl.roeicoach.analysis.Timing
import nl.roeicoach.core.BoatSample
import nl.roeicoach.core.Landmark
import nl.roeicoach.core.PersonRoi
import nl.roeicoach.core.Pt
import nl.roeicoach.core.RawFrame
import nl.roeicoach.core.Roi
import nl.roeicoach.live.GpsPoint
import nl.roeicoach.video.VideoInfo
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream


/**
 * LEGACY-KOPIE (testgereedschap, fase 9b-5): de `RawStore` van vóór de verhuizing naar `:storage`, letterlijk, met `android.util.JsonWriter`/`JsonReader` en `java.util.zip`.
 * Dient om te bewijzen dat de nieuwe Okio-versie dezelfde bytes schrijft en bestanden van de oude versie leest. Niet gebruiken in productiecode.
 *
 * De volledige per-frame-uitkomst van een analyse als gecomprimeerd JSON-bestand (`.json.gz`) naast de database. Het bevat de ruwe landmarks van de
 * roeier (33 punten per beeld), de romp- en bootpunt-metingen en het volgkader: alles wat de rekenkern uit :core nodig heeft. Heropenen leest dit
 * bestand en draait alleen de rekenkern (seconden); de video hoeft niet opnieuw door het model. Positie 6 decimalen (genormaliseerd: < 0,003 px op
 * 1080p), zichtbaarheid 4, bootmeting 3. Formaat: `roei-coach-session-raw`, schemaVersion 1.
 */
object LegacyRawStore {
    const val FORMAT = "roei-coach-session-raw"
    const val SCHEMA = 1

    fun write(file: File, b: RawBundle) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        GZIPOutputStream(tmp.outputStream().buffered(1 shl 16)).use { write(it, b) }
        if (!tmp.renameTo(file)) { tmp.copyTo(file, overwrite = true); tmp.delete() }
    }

    fun write(out: OutputStream, b: RawBundle) {
        val w = JsonWriter(out.writer(Charsets.UTF_8).buffered(1 shl 16))
        val r = b.raw
        w.beginObject()
        w.name("format").value(FORMAT).name("schemaVersion").value(SCHEMA.toLong())
        w.name("video").beginObject().name("width").value(r.video.width.toLong()).name("height").value(r.video.height.toLong()).name("rotation").value(r.video.rotation.toLong())
            .name("durationSec").value(r.video.durationSec).name("mime").value(r.video.mime).name("frameRateHint").value(r.video.frameRateHint).endObject()
        w.name("fps").value(r.fps)
        w.name("roi").beginObject().name("x").value(r.initialRoi.x).name("y").value(r.initialRoi.y).name("w").value(r.initialRoi.w).name("h").value(r.initialRoi.h).endObject()
        w.name("startSec").value(r.startSec).name("elapsedMs").value(r.elapsedMs).name("detectedFrames").value(r.detectedFrames.toLong())
        w.name("decodedWidth").value(r.decodedWidth.toLong()).name("decodedHeight").value(r.decodedHeight.toLong())
        w.name("cropMin").value(r.cropSourceMinPx.toLong()).name("cropMax").value(r.cropSourceMaxPx.toLong())
        w.name("lostEpisodes").value(r.lostEpisodes.toLong()).name("refound").value(r.refound.toLong())
        w.name("stoppedAtSec"); if (r.stoppedAtSec == null) w.nullValue() else w.value(r.stoppedAtSec)
        w.name("footTapPx"); if (r.footTapPx == null) w.nullValue() else w.beginObject().name("x").value(r.footTapPx!!.x).name("y").value(r.footTapPx!!.y).endObject()
        w.name("footAuto").value(r.footAuto).name("autoReseeds").value(r.autoReseeds.toLong())
        w.name("tapLabel"); if (r.tapLabel == null) w.nullValue() else w.value(r.tapLabel)
        w.name("tapScale").value(r.tapScale)
        val t = r.timing
        w.name("timing").beginObject().name("decodeMs").value(t.decodeMs).name("cropMs").value(t.cropMs).name("poseMs").value(t.poseMs).name("redetectMs").value(t.redetectMs)
        w.name("decoderName"); if (t.decoderName == null) w.nullValue() else w.value(t.decoderName)
        w.name("decoderHardware"); if (t.decoderHardware == null) w.nullValue() else w.value(t.decoderHardware!!)
        w.name("softwareFallback").value(t.softwareFallback).name("delegate").value(t.delegate)
        w.name("torsoMedianPx").value(t.torsoMedianPx).name("torsoMinPx").value(t.torsoMinPx).name("cropMedianPx").value(t.cropMedianPx).name("cropMinPx").value(t.cropMinPx).endObject()
        w.name("gps").beginArray()
        for (g in b.gps) {
            w.beginObject().name("t").value(g.t).name("lat").value(g.lat).name("lon").value(g.lon)
            w.name("speed"); if (g.speedMps == null) w.nullValue() else w.value(g.speedMps)
            w.name("acc"); if (g.accuracyM == null) w.nullValue() else w.value(g.accuracyM)
            w.endObject()
        }
        w.endArray()
        w.name("frames").beginArray()
        for (f in r.frames) {
            w.beginObject().name("i").value(f.index.toLong()).name("t").value(f.timeSec)
            w.name("p").beginArray()
            f.persons.firstOrNull()?.forEach { w.value(round(it.x, 6)); w.value(round(it.y, 6)); w.value(round(it.v, 4)) }
            w.endArray()
            sample(w, "b", f.boat); sample(w, "tp", f.tap)
            f.rois?.firstOrNull()?.roi?.let { w.name("roi").beginArray().value(round(it.x, 6)).value(round(it.y, 6)).value(round(it.w, 6)).value(round(it.h, 6)).endArray() }
            w.endObject()
        }
        w.endArray()
        w.endObject()
        w.close()
    }

    private fun sample(w: JsonWriter, name: String, b: BoatSample?) {
        if (b == null) return
        w.name(name).beginArray().value(round(b.tx, 3)).value(round(b.ty, 3)).value(if (b.ok) 1L else 0L).value(b.inliers.toLong()).endArray()
    }

    private fun round(x: Double, d: Int): Double { val m = Math.pow(10.0, d.toDouble()); return Math.round(x * m) / m }

    fun read(file: File): RawBundle = GZIPInputStream(file.inputStream().buffered(1 shl 16)).use { read(it) }

    fun read(input: InputStream): RawBundle {
        val r = JsonReader(input.reader(Charsets.UTF_8).buffered(1 shl 16))
        var video: VideoInfo? = null
        var fps = 30.0
        var roi = Roi(0.0, 0.0, 1.0, 1.0)
        var startSec = 0.0; var elapsedMs = 0L; var detected = 0; var dw = 0; var dh = 0; var cmin = 0; var cmax = 0; var lost = 0; var refound = 0
        var stopped: Double? = null; var foot: Pt? = null; var footAuto = false; var reseeds = 0; var tapLabel: String? = null; var tapScale = 1.0
        var timing = Timing(0, 0, 0, 0, null, null, false, "CPU", 0.0, 0.0, 0.0, 0.0)
        val gps = ArrayList<GpsPoint>()
        val frames = ArrayList<RawFrame>()
        r.beginObject()
        while (r.hasNext()) when (r.nextName()) {
            "schemaVersion" -> { val v = r.nextInt(); require(v <= SCHEMA) { "onbekende schemaVersion $v" } }
            "video" -> {
                var w = 0; var h = 0; var rot = 0; var dur = 0.0; var mime = ""; var hint = 30.0
                r.beginObject()
                while (r.hasNext()) when (r.nextName()) { "width" -> w = r.nextInt(); "height" -> h = r.nextInt(); "rotation" -> rot = r.nextInt(); "durationSec" -> dur = r.nextDouble(); "mime" -> mime = r.nextString(); "frameRateHint" -> hint = r.nextDouble(); else -> r.skipValue() }
                r.endObject()
                video = VideoInfo(w, h, rot, dur, mime, hint)
            }
            "fps" -> fps = r.nextDouble()
            "roi" -> { var x = 0.0; var y = 0.0; var w = 1.0; var h = 1.0; r.beginObject(); while (r.hasNext()) when (r.nextName()) { "x" -> x = r.nextDouble(); "y" -> y = r.nextDouble(); "w" -> w = r.nextDouble(); "h" -> h = r.nextDouble(); else -> r.skipValue() }; r.endObject(); roi = Roi(x, y, w, h) }
            "startSec" -> startSec = r.nextDouble()
            "elapsedMs" -> elapsedMs = r.nextLong()
            "detectedFrames" -> detected = r.nextInt()
            "decodedWidth" -> dw = r.nextInt(); "decodedHeight" -> dh = r.nextInt()
            "cropMin" -> cmin = r.nextInt(); "cropMax" -> cmax = r.nextInt()
            "lostEpisodes" -> lost = r.nextInt(); "refound" -> refound = r.nextInt()
            "stoppedAtSec" -> if (r.peek() == JsonToken.NULL) r.nextNull() else stopped = r.nextDouble()
            "footTapPx" -> if (r.peek() == JsonToken.NULL) r.nextNull() else { var x = 0.0; var y = 0.0; r.beginObject(); while (r.hasNext()) when (r.nextName()) { "x" -> x = r.nextDouble(); "y" -> y = r.nextDouble(); else -> r.skipValue() }; r.endObject(); foot = Pt(x, y) }
            "footAuto" -> footAuto = r.nextBoolean()
            "autoReseeds" -> reseeds = r.nextInt()
            "tapLabel" -> if (r.peek() == JsonToken.NULL) r.nextNull() else tapLabel = r.nextString()
            "tapScale" -> tapScale = r.nextDouble()
            "timing" -> timing = readTiming(r)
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
            "frames" -> { r.beginArray(); while (r.hasNext()) frames.add(readFrame(r)); r.endArray() }
            else -> r.skipValue()
        }
        r.endObject()
        r.close()
        val raw = RawExtraction(
            requireNotNull(video) { "video ontbreekt" }, fps, frames, roi, elapsedMs, detected, startSec, dw, dh, cmin, cmax, lost, refound, timing, stopped,
            foot, footAuto, reseeds, tapLabel, tapScale,
        )
        return RawBundle(raw, gps)
    }

    private fun readTiming(r: JsonReader): Timing {
        var dec = 0L; var crop = 0L; var pose = 0L; var redet = 0L; var name: String? = null; var hw: Boolean? = null; var sw = false; var delegate = "CPU"
        var tm = 0.0; var tmin = 0.0; var cm = 0.0; var cmin = 0.0
        r.beginObject()
        while (r.hasNext()) when (r.nextName()) {
            "decodeMs" -> dec = r.nextLong(); "cropMs" -> crop = r.nextLong(); "poseMs" -> pose = r.nextLong(); "redetectMs" -> redet = r.nextLong()
            "decoderName" -> if (r.peek() == JsonToken.NULL) r.nextNull() else name = r.nextString()
            "decoderHardware" -> if (r.peek() == JsonToken.NULL) r.nextNull() else hw = r.nextBoolean()
            "softwareFallback" -> sw = r.nextBoolean(); "delegate" -> delegate = r.nextString()
            "torsoMedianPx" -> tm = r.nextDouble(); "torsoMinPx" -> tmin = r.nextDouble(); "cropMedianPx" -> cm = r.nextDouble(); "cropMinPx" -> cmin = r.nextDouble()
            else -> r.skipValue()
        }
        r.endObject()
        return Timing(dec, crop, pose, redet, name, hw, sw, delegate, tm, tmin, cm, cmin)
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
