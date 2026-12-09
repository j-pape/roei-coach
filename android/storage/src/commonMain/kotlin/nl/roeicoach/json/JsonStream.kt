package nl.roeicoach.json

import okio.Buffer
import okio.BufferedSink
import okio.BufferedSource
import okio.IOException

/**
 * Streamende JSON-lezer en -schrijver in common (Okio), met dezelfde werking als `android.util.JsonReader` en `JsonWriter` waarmee `:app` tot fase 9b-4 de
 * bestanden op schijf schreef en las: dezelfde regelwaarde (geen witruimte), dezelfde getalopmaak (`Double.toString`) en dezelfde ontsnapping. Zo blijven bestaande
 * bestanden leesbaar en geeft een Android-bouw dezelfde bytes als vroeger (zie `JsonCompatTest` in `:app`, die tegen de echte Android-klassen vergelijkt).
 */
enum class JsonToken { BEGIN_ARRAY, END_ARRAY, BEGIN_OBJECT, END_OBJECT, NAME, STRING, NUMBER, BOOLEAN, NULL, END_DOCUMENT }

class JsonParseException(message: String) : IOException(message)

/** Trekt een JSON-document uit een [BufferedSource] (UTF-8), token voor token. De lezer is soepel met scheidingstekens: komma's en dubbele punten worden overgeslagen. */
class JsonPull(private val src: BufferedSource) : AutoCloseable {
    private var peeked: JsonToken? = null

    private fun fail(msg: String): Nothing = throw JsonParseException(msg)

    /** Eerstvolgende byte zonder hem te verbruiken; -1 aan het einde. */
    private fun peekByte(): Int = if (src.exhausted()) -1 else (src.buffer[0].toInt() and 0xFF)
    private fun readByte(): Int = (src.readByte().toInt() and 0xFF)

    /** Slaat witruimte en scheidingstekens over en geeft de eerstvolgende betekenisvolle byte (niet verbruikt). */
    private fun skipFiller(): Int {
        while (true) {
            val b = peekByte()
            if (b == -1) return -1
            if (b == ' '.code || b == '\n'.code || b == '\r'.code || b == '\t'.code || b == ','.code || b == ':'.code) src.skip(1) else return b
        }
    }

    fun peek(): JsonToken {
        peeked?.let { return it }
        val b = skipFiller()
        val t = when {
            b == -1 -> JsonToken.END_DOCUMENT
            b == '{'.code -> JsonToken.BEGIN_OBJECT
            b == '}'.code -> JsonToken.END_OBJECT
            b == '['.code -> JsonToken.BEGIN_ARRAY
            b == ']'.code -> JsonToken.END_ARRAY
            b == '"'.code -> if (nameExpected()) JsonToken.NAME else JsonToken.STRING
            b == 't'.code || b == 'f'.code -> JsonToken.BOOLEAN
            b == 'n'.code -> JsonToken.NULL
            else -> JsonToken.NUMBER
        }
        peeked = t
        return t
    }

    // Een tekenreeks is een naam als hij direct na `{` of na een waarde in een object komt; dat houden we bij met een stapel (true = object, false = array)
    private val stack = ArrayList<Boolean>()
    private var valueSinceName = true // in een object: is de waarde van de vorige naam al gelezen?

    private fun nameExpected(): Boolean = stack.isNotEmpty() && stack.last() && valueSinceName

    fun hasNext(): Boolean {
        val t = peek()
        return t != JsonToken.END_OBJECT && t != JsonToken.END_ARRAY && t != JsonToken.END_DOCUMENT
    }

    private fun expect(t: JsonToken) {
        val p = peek()
        if (p != t) fail("verwacht $t maar kreeg $p")
    }

    fun beginObject() { expect(JsonToken.BEGIN_OBJECT); src.skip(1); peeked = null; stack.add(true); valueSinceName = true }
    fun beginArray() { expect(JsonToken.BEGIN_ARRAY); src.skip(1); peeked = null; stack.add(false) }
    fun endObject() { expect(JsonToken.END_OBJECT); src.skip(1); peeked = null; stack.removeAt(stack.size - 1); afterValue() }
    fun endArray() { expect(JsonToken.END_ARRAY); src.skip(1); peeked = null; stack.removeAt(stack.size - 1); afterValue() }

    private fun afterValue() { valueSinceName = true }

    fun nextName(): String {
        expect(JsonToken.NAME)
        val s = readString()
        peeked = null
        valueSinceName = false
        return s
    }

    fun nextString(): String {
        val t = peek()
        val s = when (t) {
            JsonToken.STRING -> readString()
            JsonToken.NUMBER -> readNumberToken()
            else -> fail("verwacht een tekst maar kreeg $t")
        }
        peeked = null; afterValue()
        return s
    }

    fun nextBoolean(): Boolean {
        expect(JsonToken.BOOLEAN)
        val b = readByte()
        val v = if (b == 't'.code) { skipLiteral("rue"); true } else { skipLiteral("alse"); false }
        peeked = null; afterValue()
        return v
    }

    fun nextNull() {
        expect(JsonToken.NULL)
        src.skip(1); skipLiteral("ull")
        peeked = null; afterValue()
    }

    private fun skipLiteral(rest: String) { for (c in rest) if (readByte() != c.code) fail("onverwachte waarde") }

    fun nextDouble(): Double {
        val t = peek()
        val s = when (t) {
            JsonToken.NUMBER -> readNumberToken()
            JsonToken.STRING -> readString()
            else -> fail("verwacht een getal maar kreeg $t")
        }
        peeked = null; afterValue()
        return s.toDoubleOrNull() ?: fail("geen getal: $s")
    }

    fun nextLong(): Long {
        val t = peek()
        val s = when (t) {
            JsonToken.NUMBER -> readNumberToken()
            JsonToken.STRING -> readString()
            else -> fail("verwacht een getal maar kreeg $t")
        }
        peeked = null; afterValue()
        s.toLongOrNull()?.let { return it }
        val d = s.toDoubleOrNull() ?: fail("geen getal: $s")
        val l = d.toLong()
        if (l.toDouble() != d) fail("geen geheel getal: $s")
        return l
    }

    fun nextInt(): Int {
        val l = nextLong()
        if (l < Int.MIN_VALUE || l > Int.MAX_VALUE) fail("getal past niet in een Int: $l")
        return l.toInt()
    }

    /** Slaat de volgende waarde over (ook een hele geneste structuur). */
    fun skipValue() {
        var depth = 0
        do {
            when (peek()) {
                JsonToken.BEGIN_ARRAY -> { beginArray(); depth++ }
                JsonToken.BEGIN_OBJECT -> { beginObject(); depth++ }
                JsonToken.END_ARRAY -> { endArray(); depth-- }
                JsonToken.END_OBJECT -> { endObject(); depth-- }
                JsonToken.NAME -> { nextName() }
                JsonToken.STRING -> nextString()
                JsonToken.NUMBER -> nextString()
                JsonToken.BOOLEAN -> nextBoolean()
                JsonToken.NULL -> nextNull()
                JsonToken.END_DOCUMENT -> fail("onverwacht einde van het document")
            }
        } while (depth > 0)
    }

    override fun close() { src.close() }

    private fun readNumberToken(): String {
        val sb = StringBuilder()
        while (true) {
            val b = peekByte()
            if (b == -1 || b == ','.code || b == '}'.code || b == ']'.code || b == ' '.code || b == '\n'.code || b == '\r'.code || b == '\t'.code || b == ':'.code) break
            sb.append(b.toChar()); src.skip(1)
        }
        if (sb.isEmpty()) fail("onverwacht teken")
        return sb.toString()
    }

    private fun readString(): String {
        if (readByte() != '"'.code) fail("tekst verwacht")
        val raw = Buffer()
        var needsUnescape = false
        while (true) {
            val b = if (src.exhausted()) fail("tekst niet afgesloten") else readByte()
            if (b == '"'.code) break
            if (b == '\\'.code) {
                needsUnescape = true
                raw.writeByte(b)
                raw.writeByte(readByte())
            } else raw.writeByte(b)
        }
        val text = raw.readUtf8()
        return if (needsUnescape) unescape(text) else text
    }

    private fun unescape(t: String): String {
        val sb = StringBuilder(t.length)
        var i = 0
        while (i < t.length) {
            val c = t[i++]
            if (c != '\\') { sb.append(c); continue }
            when (val e = t[i++]) {
                'n' -> sb.append('\n'); 'r' -> sb.append('\r'); 't' -> sb.append('\t'); 'b' -> sb.append('\b'); 'f' -> sb.append('\u000C')
                'u' -> { sb.append(t.substring(i, i + 4).toInt(16).toChar()); i += 4 }
                else -> sb.append(e)
            }
        }
        return sb.toString()
    }
}

/** Schrijft JSON zonder witruimte, zoals `android.util.JsonWriter` (zonder inspringing). Niet-eindige getallen zijn niet toegestaan. */
class JsonStreamWriter(private val out: BufferedSink) : AutoCloseable {
    private val stack = ArrayList<Char>() // 'o' of 'a'
    private val first = ArrayList<Boolean>()
    private var pendingName: String? = null

    private fun beforeValue() {
        val name = pendingName
        if (stack.isEmpty()) return
        val top = stack.size - 1
        if (!first[top]) out.writeUtf8(",")
        first[top] = false
        if (stack[top] == 'o') {
            requireNotNull(name) { "naam ontbreekt" }
            writeString(name); out.writeUtf8(":")
            pendingName = null
        }
    }

    fun beginObject(): JsonStreamWriter { beforeValue(); out.writeUtf8("{"); stack.add('o'); first.add(true); return this }
    fun endObject(): JsonStreamWriter { out.writeUtf8("}"); stack.removeAt(stack.size - 1); first.removeAt(first.size - 1); return this }
    fun beginArray(): JsonStreamWriter { beforeValue(); out.writeUtf8("["); stack.add('a'); first.add(true); return this }
    fun endArray(): JsonStreamWriter { out.writeUtf8("]"); stack.removeAt(stack.size - 1); first.removeAt(first.size - 1); return this }

    fun name(n: String): JsonStreamWriter { pendingName = n; return this }

    fun nullValue(): JsonStreamWriter { beforeValue(); out.writeUtf8("null"); return this }
    fun value(v: String?): JsonStreamWriter { if (v == null) return nullValue(); beforeValue(); writeString(v); return this }
    fun value(v: Boolean): JsonStreamWriter { beforeValue(); out.writeUtf8(if (v) "true" else "false"); return this }
    fun value(v: Long): JsonStreamWriter { beforeValue(); out.writeUtf8(v.toString()); return this }
    fun value(v: Int): JsonStreamWriter = value(v.toLong())
    fun value(v: Double): JsonStreamWriter {
        require(!v.isNaN() && !v.isInfinite()) { "getal moet eindig zijn: $v" }
        beforeValue(); out.writeUtf8(v.toString()); return this
    }

    fun flush() { out.flush() }
    override fun close() { out.close() }

    private fun writeString(s: String) {
        val sb = StringBuilder(s.length + 2)
        sb.append('"')
        for (c in s) when (c) {
            '"' -> sb.append("\\\""); '\\' -> sb.append("\\\\")
            '\t' -> sb.append("\\t"); '\b' -> sb.append("\\b"); '\n' -> sb.append("\\n"); '\r' -> sb.append("\\r"); '\u000C' -> sb.append("\\f")
            ' ', ' ' -> sb.append("\\u").append(hex4(c.code))
            else -> if (c.code <= 0x1F) sb.append("\\u").append(hex4(c.code)) else sb.append(c)
        }
        sb.append('"')
        out.writeUtf8(sb.toString())
    }

    private fun hex4(v: Int): String = "0123456789abcdef".let { h -> "" + h[(v shr 12) and 15] + h[(v shr 8) and 15] + h[(v shr 4) and 15] + h[v and 15] } // android: "\\u%04x"
}
