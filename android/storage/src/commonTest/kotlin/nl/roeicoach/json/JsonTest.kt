package nl.roeicoach.json

import okio.Buffer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class JsonTest {
    private fun written(block: (JsonStreamWriter) -> Unit): String {
        val b = Buffer()
        val w = JsonStreamWriter(b)
        block(w)
        w.flush()
        return b.readUtf8()
    }

    @Test fun streamWriterHasNoWhitespaceAndEscapes() {
        val t = written { w ->
            w.beginObject().name("a").value(1L).name("b").beginArray().value(2.5).value("x\"y\\z\n\u0001").value(true).nullValue().endArray()
                .name("c").beginObject().endObject().endObject()
        }
        assertEquals("{\"a\":1,\"b\":[2.5,\"x\\\"y\\\\z\\n\\u0001\",true,null],\"c\":{}}", t)
    }

    @Test fun streamWriterRefusesNonFiniteNumbers() {
        assertFailsWith<IllegalArgumentException> { written { it.beginArray().value(Double.NaN) } }
        assertFailsWith<IllegalArgumentException> { written { it.beginArray().value(Double.POSITIVE_INFINITY) } }
    }

    @Test fun pullReaderReadsNestedDocumentsAndSkips() {
        val text = "{\"naam\":\"Jos \\u00e9\\n\",\"n\":[1,2.5,-3e2],\"skip\":{\"x\":[1,{\"y\":null}],\"z\":\"s\"},\"ok\":true,\"nul\":null,\"l\":12345678901}"
        val r = JsonPull(Buffer().writeUtf8(text))
        r.beginObject()
        var name = ""; val nums = ArrayList<Double>(); var ok = false; var sawNull = false; var l = 0L
        while (r.hasNext()) when (r.nextName()) {
            "naam" -> name = r.nextString()
            "n" -> { r.beginArray(); while (r.hasNext()) nums += r.nextDouble(); r.endArray() }
            "ok" -> ok = r.nextBoolean()
            "nul" -> { r.nextNull(); sawNull = true }
            "l" -> l = r.nextLong()
            else -> r.skipValue()
        }
        r.endObject()
        assertEquals("Jos \u00e9\n", name)
        assertEquals(listOf(1.0, 2.5, -300.0), nums)
        assertTrue(ok && sawNull)
        assertEquals(12345678901L, l)
        assertEquals(JsonToken.END_DOCUMENT, r.peek())
    }

    @Test fun pullReaderAcceptsIntegersWrittenAsDoubles() {
        val r = JsonPull(Buffer().writeUtf8("[3.0,4]"))
        r.beginArray()
        assertEquals(3, r.nextInt())
        assertEquals(4, r.nextInt())
        r.endArray()
    }

    @Test fun writerAndReaderAgreeOnDoublesBitForBit() {
        val values = listOf(0.0, 1.0, -2.5, 0.1 + 0.2, 1e-7, 123456.789012, 1e21, 0.30000000000000004, 52.3702157, 0.6190476190476191)
        val t = written { w -> w.beginArray(); values.forEach { w.value(it) }; w.endArray() }
        val r = JsonPull(Buffer().writeUtf8(t))
        r.beginArray()
        val back = ArrayList<Double>()
        while (r.hasNext()) back += r.nextDouble()
        r.endArray()
        assertEquals(values, back)
    }

    @Test fun treeWriterFollowsOrgJsonRules() {
        val o = JsonObj().put("a", 3.0).put("b", 0.5).put("c", 7).put("d", "x/y\"z").put("n", JsonNull).put("neg", -0.0).put("gone", null as Any?)
            .put("arr", JsonArr().put(1).put(2.5).put(JsonNull).put("s")).put("o", JsonObj().put("k", true))
        assertEquals("{\"a\":3,\"b\":0.5,\"c\":7,\"d\":\"x\\/y\\\"z\",\"n\":null,\"neg\":-0,\"arr\":[1,2.5,null,\"s\"],\"o\":{\"k\":true}}", o.toString())
        assertTrue(!o.has("gone"))
    }

    @Test fun treeReaderCoercesLikeOrgJson() {
        val o = JsonObj("{\"mode\":\"offline\",\"n\":3,\"f\":2.5,\"t\":true,\"nul\":null,\"arr\":[1,null,\"x\"],\"o\":{\"p\":1}}")
        assertEquals("offline", o.optString("mode"))
        assertEquals("", o.optString("absent"))
        assertEquals("null", o.optString("nul"))
        assertEquals("3", o.optString("n"))
        assertEquals(3, o.getInt("n")); assertEquals(3.0, o.getDouble("n")); assertEquals(2, o.optInt("f"))
        assertEquals(-1, o.optInt("absent", -1))
        assertTrue(o.getBoolean("t")); assertTrue(o.optBoolean("absent", true))
        assertTrue(o.isNull("nul")); assertTrue(o.isNull("absent")); assertTrue(o.has("nul"))
        val a = o.getJSONArray("arr")
        assertEquals(3, a.length()); assertTrue(a.isNull(1)); assertEquals("x", a.getString(2)); assertEquals(1, a.getInt(0))
        assertEquals(1, o.getJSONObject("o").getInt("p"))
        assertNull(o.optJSONObject("absent"))
        assertFailsWith<JsonException> { o.getString("absent") }
        assertFailsWith<JsonException> { JsonObj("[1]") }
    }

    @Test fun treeRoundTripKeepsInsertionOrderAndNumbers() {
        val text = "{\"z\":1,\"a\":[0.25,3],\"m\":{\"q\":\"\\u00e9\"}}"
        val o = JsonObj(text)
        assertEquals(listOf("z", "a", "m"), o.keys())
        assertEquals("{\"z\":1,\"a\":[0.25,3],\"m\":{\"q\":\"\u00e9\"}}", o.toString())
    }

    @Test fun javaRoundRoundsHalfUp() {
        assertEquals(3L, javaRound(2.5)); assertEquals(-2L, javaRound(-2.5)); assertEquals(1L, javaRound(0.5)); assertEquals(0L, javaRound(0.49999999999999994))
        assertEquals(0.123457, roundTo(0.1234567891, 6))
        assertEquals(1.3, roundTo(1.25, 1)) // half-up, not to even
    }
}
