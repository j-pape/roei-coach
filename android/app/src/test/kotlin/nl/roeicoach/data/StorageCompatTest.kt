package nl.roeicoach.data

import android.util.JsonWriter
import nl.roeicoach.analysis.RawExtraction
import nl.roeicoach.analysis.Timing
import nl.roeicoach.analysis.VideoAnalyzer
import nl.roeicoach.core.AnalysisMode
import nl.roeicoach.core.BoatSample
import nl.roeicoach.core.PersonRoi
import nl.roeicoach.core.Pt
import nl.roeicoach.core.RawFrame
import nl.roeicoach.core.Roi
import nl.roeicoach.json.JsonArr
import nl.roeicoach.json.JsonNull
import nl.roeicoach.json.JsonObj
import nl.roeicoach.json.JsonPull
import nl.roeicoach.json.JsonStreamWriter
import nl.roeicoach.json.JsonToken
import nl.roeicoach.live.GpsPoint
import nl.roeicoach.live.SidecarWriter
import nl.roeicoach.live.SidecarReader
import nl.roeicoach.live.read
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.OutputStreamWriter
import java.util.Random

/**
 * Fase 9b-5: de opslaglaag in :storage schrijft JSON met een eigen kleine schrijver/lezer in common in plaats van `android.util.JsonWriter`/`JsonReader` en `org.json`. Deze tests
 * vergelijken tegen de echte Android-klassen (Robolectric draait de Android-implementatie) en bewijzen dat de uitvoer **byte-gelijk** is, dat bestanden van de oude versie
 * leesbaar blijven en andersom. De `LegacyRawStore` is de oude `RawStore`, letterlijk.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class StorageCompatTest {
    private val nasty = listOf("", "gewoon", "a\"b\\c/d", "tab\there\nregel\r\u000c\b", "\u0001\u001f\u007f", "é ü € 🚣   ", "{\"x\":[1,2]}")

    private fun doubles(): List<Double> {
        val r = Random(42)
        val fixed = listOf(0.0, -0.0, 1.0, -1.0, 0.5, 1e-5, 1.0E-7, 123456789.123, 1e21, 1e-300, 0.1 + 0.2, Math.PI, 3.0, 1e6, 1e7, 12345678.9, 2.5e-3, Double.MIN_VALUE, Double.MAX_VALUE, 9007199254740993.0)
        val random = List(3000) { i -> (r.nextDouble() - 0.5) * Math.pow(10.0, (i % 17 - 6).toDouble()) }
        val rounded = List(500) { Math.round(r.nextDouble() * 1e6) / 1e6 }
        return fixed + random + rounded
    }

    private fun streamOldAndNew(write: (old: JsonWriter?, new: JsonStreamWriter?) -> Unit): Pair<String, String> {
        val oldOut = ByteArrayOutputStream()
        val oldW = JsonWriter(OutputStreamWriter(oldOut, Charsets.UTF_8))
        write(oldW, null); oldW.close()
        val buf = Buffer()
        val newW = JsonStreamWriter(buf)
        write(null, newW); newW.flush()
        return oldOut.toString("UTF-8") to buf.readUtf8()
    }

    @Test fun streamWriterGivesTheSameTextAsAndroidJsonWriter() {
        val ds = doubles().filter { !it.isNaN() && !it.isInfinite() }
        val (old, new) = streamOldAndNew { o, n ->
            fun obj() { o?.beginObject(); n?.beginObject() }
            fun end() { o?.endObject(); n?.endObject() }
            fun arr(name: String) { o?.name(name)?.beginArray(); n?.name(name)?.beginArray() }
            fun endArr() { o?.endArray(); n?.endArray() }
            obj()
            arr("d"); for (d in ds) { o?.value(d); n?.value(d) }; endArr()
            arr("s"); for (s in nasty) { o?.value(s); n?.value(s) }; endArr()
            arr("l"); for (l in listOf(0L, -1L, Long.MAX_VALUE, Long.MIN_VALUE, 1234567890123L)) { o?.value(l); n?.value(l) }; endArr()
            arr("b"); for (b in listOf(true, false)) { o?.value(b); n?.value(b) }; endArr()
            o?.name("n")?.nullValue(); n?.name("n")?.nullValue()
            o?.name("nested"); n?.name("nested"); obj(); o?.name("x")?.value(1L); n?.name("x")?.value(1L); o?.name("o"); n?.name("o"); obj(); end(); end()
            o?.name("e")?.beginArray()?.endArray(); n?.name("e")?.beginArray()?.endArray()
            o?.name("tekst\"sleutel/")?.value("w"); n?.name("tekst\"sleutel/")?.value("w")
            end()
        }
        assertEquals(old, new)
        assertTrue(old.length > 20_000)
    }

    @Test fun pullReaderReadsWhatAndroidJsonWriterWrote() {
        val ds = doubles().filter { !it.isNaN() && !it.isInfinite() }
        val oldOut = ByteArrayOutputStream()
        JsonWriter(OutputStreamWriter(oldOut, Charsets.UTF_8)).let { o ->
            o.beginObject(); o.name("d").beginArray(); for (d in ds) o.value(d); o.endArray()
            o.name("s").beginArray(); for (s in nasty) o.value(s); o.endArray()
            o.name("n").nullValue(); o.name("b").value(true); o.name("l").value(Long.MIN_VALUE); o.name("i").value(7L)
            o.name("skip").beginObject().name("a").beginArray().value(1L).value("x").endArray().endObject(); o.name("last").value("einde"); o.endObject()
            o.close()
        }
        val r = JsonPull(Buffer().writeUtf8(oldOut.toString("UTF-8")))
        r.beginObject()
        val gotD = ArrayList<Double>(); val gotS = ArrayList<String>(); var last = ""
        var nullSeen = false; var b = false; var l = 0L; var i = 0
        while (r.hasNext()) when (r.nextName()) {
            "d" -> { r.beginArray(); while (r.hasNext()) gotD += r.nextDouble(); r.endArray() }
            "s" -> { r.beginArray(); while (r.hasNext()) gotS += r.nextString(); r.endArray() }
            "n" -> { assertEquals(JsonToken.NULL, r.peek()); r.nextNull(); nullSeen = true }
            "b" -> b = r.nextBoolean()
            "l" -> l = r.nextLong()
            "i" -> i = r.nextInt()
            "last" -> last = r.nextString()
            else -> r.skipValue()
        }
        r.endObject()
        assertEquals(ds, gotD) // dezelfde bits (Double.equals)
        assertEquals(nasty, gotS)
        assertTrue(nullSeen && b); assertEquals(Long.MIN_VALUE, l); assertEquals(7, i); assertEquals("einde", last)
    }

    @Test fun treeWriterGivesTheSameTextAsOrgJson() {
        val ds = doubles().filter { !it.isNaN() && !it.isInfinite() }
        val o = JSONObject(); val n = JsonObj()
        val oa = JSONArray(); val na = JsonArr()
        for (d in ds) { oa.put(d); na.put(d) }
        o.put("d", oa); n.put("d", na)
        val os = JSONArray(); val ns = JsonArr()
        for (s in nasty) { os.put(s); ns.put(s) }
        o.put("s", os); n.put("s", ns)
        o.put("null", JSONObject.NULL); n.put("null", JsonNull)
        o.put("int", 42); n.put("int", 42); o.put("long", Long.MAX_VALUE); n.put("long", Long.MAX_VALUE); o.put("bool", true); n.put("bool", true)
        o.put("gone", null as Any?); n.put("gone", null as Any?) // put(null) haalt de sleutel weg
        o.put("strings", JSONArray(listOf("a", "b/c"))); n.put("strings", JsonArr(listOf("a", "b/c")))
        o.put("sleutel/\"x", "w"); n.put("sleutel/\"x", "w")
        o.put("neg0", -0.0); n.put("neg0", -0.0)
        o.put("nested", JSONObject().put("a", JSONArray().put(JSONObject().put("k", 1.5)).put(JSONObject.NULL))); n.put("nested", JsonObj().put("a", JsonArr().put(JsonObj().put("k", 1.5)).put(JsonNull)))
        assertEquals(o.toString(), n.toString())
    }

    @Test fun treeReaderGivesTheSameValuesAsOrgJson() {
        val text = """{"mode":"offline","method":"x","hullTracking":false,"n":3,"f":2.5,"big":12345678901234,"neg":-4,"e":1.5E-4,"t":"a\"b\\c\/d\né","nul":null,"arr":[1,2.5,null,"s",true,{"k":1}],"o":{"p":[]}}"""
        val o = JSONObject(text); val n = JsonObj(text)
        for (k in listOf("mode", "method", "t", "n", "f", "nul", "absent")) assertEquals(k, o.optString(k), n.optString(k))
        assertEquals(o.optBoolean("hullTracking", true), n.optBoolean("hullTracking", true))
        assertEquals(o.optBoolean("absent", true), n.optBoolean("absent", true))
        for (k in listOf("n", "neg", "f", "absent")) { assertEquals(o.optInt(k, -9), n.optInt(k, -9)); assertEquals(o.optDouble(k, -9.0), n.optDouble(k, -9.0), 0.0) }
        assertEquals(o.getLong("big"), n.getLong("big")); assertEquals(o.getDouble("e"), n.getDouble("e"), 0.0)
        assertEquals(o.isNull("nul"), n.isNull("nul")); assertEquals(o.isNull("absent"), n.isNull("absent")); assertEquals(o.has("nul"), n.has("nul"))
        assertEquals(o.getJSONArray("arr").length(), n.getJSONArray("arr").length())
        assertEquals(o.getJSONArray("arr").getDouble(1), n.getJSONArray("arr").getDouble(1), 0.0)
        assertEquals(o.getJSONArray("arr").isNull(2), n.getJSONArray("arr").isNull(2))
        assertEquals(o.getJSONArray("arr").getString(3), n.getJSONArray("arr").getString(3))
        assertEquals(o.getJSONArray("arr").getJSONObject(5).getInt("k"), n.getJSONArray("arr").getJSONObject(5).getInt("k"))
        assertEquals(0, n.getJSONObject("o").getJSONArray("p").length())
    }

    /** De databasekolommen met JSON (kentallen, O-diagram, instellingen, erg-synchronisatie) geven dezelfde tekst als vóór de verhuizing. */
    @Test fun sessionSettingsAndKpiTextsAreUnchanged() {
        val s = SessionSettings(VideoAnalyzer.PARAMS.strokes.method, AnalysisMode.Offline, "GPU", true)
        val legacy = JSONObject().put("method", s.method.id).put("mode", s.mode.name.lowercase()).put("delegate", s.delegate).put("hullTracking", s.hullTracking).put("events", s.events.id).toString()
        assertEquals(legacy, s.toJson())
        val d = SessionAnalytics.derive(nl.roeicoach.analysis.AnalysisResult.compute("J06.mp4", GoldenInput.raw("J06"), VideoAnalyzer.PARAMS, AnalysisMode.Offline), null, null)
        val k = d.kpiMean!!
        val legacyKpis = JSONObject().also { o -> for (id in nl.roeicoach.core.KPI_IDS) k[id]?.let { v -> o.put(id, if (v.isNaN() || v.isInfinite()) JSONObject.NULL else Math.round(v * 1e6) / 1e6) } }.toString()
        assertEquals(legacyKpis, SessionJson.kpis(k))
        assertTrue(legacyKpis.length > 50)
    }

    private fun bundle(): RawBundle {
        val base = GoldenInput.raw("J06")
        // varianten die J06 zelf niet heeft: volgkader, tikmeting, GPS met en zonder waarden, een gestopte analyse, een getikt bootpunt
        val frames = base.frames.mapIndexed { i, f ->
            if (i % 3 == 0) RawFrame(f.index, f.timeSec, f.persons, listOf(PersonRoi(0, Roi(0.1234567891, 0.2, 0.3, 0.4))), f.boat, BoatSample(1.23456, -2.5, i % 2 == 0, i)) else f
        }
        val timing = Timing(120, 340, 5600, 78, "c2.qti.avc.decoder", true, false, "GPU", 61.234, 50.0, 100.5, 80.25)
        val raw = RawExtraction(
            base.video, base.fps, frames, base.initialRoi, 98765, base.detectedFrames, 1.5, 1920, 1080, 240, 960, 2, 1, timing, 12.5,
            footTapPx = Pt(1234.5, 678.25), footAuto = true, autoReseeds = 3, tapLabel = "tap-auto", tapScale = 0.8,
        )
        val gps = listOf(GpsPoint(0.0, 52.3702157, 4.8951679, 4.25, 3.5), GpsPoint(1.0, 52.3702, 4.89517, null, null), GpsPoint(2.5, 52.0, 5.0, 0.0, 12.0))
        return RawBundle(raw, gps)
    }

    @Test fun rawBundleBytesAreIdenticalToTheOldRawStore() {
        val b = bundle()
        val old = ByteArrayOutputStream().also { LegacyRawStore.write(it, b) }.toByteArray()
        val new = Buffer().also { RawStore.write(it, b) }.readByteArray()
        assertTrue(old.size > 100_000)
        assertArrayEquals(old, new)
    }

    @Test fun newRawStoreReadsAFileOfTheOldOneAndTheOldReadsTheNew() {
        val b = bundle()
        val oldBytes = ByteArrayOutputStream().also { LegacyRawStore.write(it, b) }.toByteArray()
        val fromOld = RawStore.read(Buffer().write(oldBytes))
        val newBytes = Buffer().also { RawStore.write(it, b) }.readByteArray()
        val fromOldReader = LegacyRawStore.read(newBytes.inputStream())
        for (back in listOf(fromOld, fromOldReader)) {
            assertEquals(b.raw.frames.size, back.raw.frames.size)
            assertEquals(b.raw.stoppedAtSec, back.raw.stoppedAtSec)
            assertEquals(b.raw.footTapPx!!.x, back.raw.footTapPx!!.x, 0.0)
            assertEquals("tap-auto", back.raw.tapLabel); assertEquals(0.8, back.raw.tapScale, 0.0)
            assertEquals("c2.qti.avc.decoder", back.raw.timing.decoderName); assertEquals(true, back.raw.timing.decoderHardware)
            assertEquals(3, back.gps.size); assertEquals(null, back.gps[1].speedMps); assertEquals(4.25, back.gps[0].speedMps!!, 0.0)
            assertTrue(back.raw.frames[3].rois!!.isNotEmpty())
        }
    }

    @Test fun sidecarFileIsIdenticalToTheOldWriterAndReadsBack() {
        val b = bundle().raw
        val header = SidecarWriter.Header("Roei-coach", "0.8.1", "b1", "dev \"x\"", "15", "v.mp4", 1920, 1080, 90, 30.0, Pt(0.5, 0.25), 1.5, "CPU", nl.roeicoach.live.SidecarClock(1_000_000_000L, "REALTIME", 5_000L, 7_000L))
        val footer = SidecarWriter.Footer(emptyList(), listOf(GpsPoint(0.5, 52.37, 4.89, 4.2, 3.0), GpsPoint(1.5, 52.38, 4.90, null, null)), "hull", "auto", Pt(10.0, 20.5), 2, 12.345, "info/\u00e9", mapOf("fps" to 29.97, "n" to 3.0))
        val oldHeader = nl.roeicoach.live.LegacySidecarWriter.Header("Roei-coach", "0.8.1", "b1", "dev \"x\"", "15", "v.mp4", 1920, 1080, 90, 30.0, Pt(0.5, 0.25), 1.5, "CPU", nl.roeicoach.live.SidecarClock(1_000_000_000L, "REALTIME", 5_000L, 7_000L))
        val oldFooter = nl.roeicoach.live.LegacySidecarWriter.Footer(emptyList(), footer.gps, "hull", "auto", Pt(10.0, 20.5), 2, 12.345, "info/\u00e9", mapOf("fps" to 29.97, "n" to 3.0))
        val f = java.io.File.createTempFile("sidecar", ".json")
        val g = java.io.File.createTempFile("sidecar-old", ".json")
        try {
            val w = SidecarWriter(f)
            w.begin(header); for (fr in b.frames.take(40)) w.addFrame(fr); w.finish(footer)
            val ow = nl.roeicoach.live.LegacySidecarWriter(g)
            ow.begin(oldHeader); for (fr in b.frames.take(40)) ow.addFrame(fr); ow.finish(oldFooter)
            assertEquals(g.readText(Charsets.UTF_8), f.readText(Charsets.UTF_8)) // byte-gelijk aan de oude schrijver
            assertTrue(f.readText().startsWith("{\"format\":\"roei-coach-live-sidecar\",\"schemaVersion\":2,\"app\":{"))
            // nieuwe lezer op beide bestanden, en de oude lezer op het nieuwe
            for (file in listOf(f, g)) {
                val d = SidecarReader.read(file)
                assertEquals(40, d.frames.size); assertEquals(2, d.gps.size); assertEquals(1920, d.width); assertEquals(2, d.schemaVersion)
            }
            val oldRead = nl.roeicoach.live.LegacySidecarReader.read(f)
            assertEquals(40, oldRead.frames.size); assertEquals(2, oldRead.gps.size)
        } finally { f.delete(); g.delete() }
    }
}
