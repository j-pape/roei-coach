package nl.roeicoach.json

import okio.Buffer
import okio.BufferedSink
import okio.BufferedSource
import okio.IOException

/**
 * Streaming JSON reader and writer in common (Okio), behaving the same as `android.util.JsonReader` and `JsonWriter`, with which `:app` wrote and read the
 * files on disk up to phase 9b-4: the same line value (no whitespace), the same number formatting (`Double.toString`) and the same escaping. This keeps existing
 * files readable and makes an Android build produce the same bytes as before (see `JsonCompatTest` in `:app`, which compares against the real Android classes).
 */
enum class JsonToken { BEGIN_ARRAY, END_ARRAY, BEGIN_OBJECT, END_OBJECT, NAME, STRING, NUMBER, BOOLEAN, NULL, END_DOCUMENT }

class JsonParseException(message: String) : IOException(message)

/** Pulls a JSON document out of a [BufferedSource] (UTF-8), token by token. The reader is lenient with separators: commas and colons are skipped. */
class JsonPull(private val src: BufferedSource) : AutoCloseable {
    private var peeked: JsonToken? = null

    private fun fail(msg: String): Nothing = throw JsonParseException(msg)

    /** Next byte without consuming it; -1 at the end. */
    private fun peekByte(): Int = if (src.exhausted()) -1 else (src.buffer[0].toInt() and 0xFF)
    private fun readByte(): Int = (src.readByte().toInt() and 0xFF)

    /** Skips whitespace and separators and returns the next meaningful byte (not consumed). */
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

    // A string is a name if it comes directly after `{` or after a value in an object; we track that with a stack (true = object, false = array)
    private val stack = ArrayList<Boolean>()
    private var valueSinceName = true // in an object: has the value of the previous name been read yet?

    private fun nameExpected(): Boolean = stack.isNotEmpty() && stack.last() && valueSinceName

    fun hasNext(): Boolean {
        val t = peek()
        return t != JsonToken.END_OBJECT && t != JsonToken.END_ARRAY && t != JsonToken.END_DOCUMENT
    }

    private fun expect(t: JsonToken) {
        val p = peek()
        if (p != t) fail("expected $t but got $p")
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
            else -> fail("expected a string but got $t")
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

    private fun skipLiteral(rest: String) { for (c in rest) if (readByte() != c.code) fail("unexpected value") }

    fun nextDouble(): Double {
        val t = peek()
        val s = when (t) {
            JsonToken.NUMBER -> readNumberToken()
            JsonToken.STRING -> readString()
            else -> fail("expected a number but got $t")
        }
        peeked = null; afterValue()
        return s.toDoubleOrNull() ?: fail("not a number: $s")
    }

    fun nextLong(): Long {
        val t = peek()
        val s = when (t) {
            JsonToken.NUMBER -> readNumberToken()
            JsonToken.STRING -> readString()
            else -> fail("expected a number but got $t")
        }
        peeked = null; afterValue()
        s.toLongOrNull()?.let { return it }
        val d = s.toDoubleOrNull() ?: fail("not a number: $s")
        val l = d.toLong()
        if (l.toDouble() != d) fail("not an integer: $s")
        return l
    }

    fun nextInt(): Int {
        val l = nextLong()
        if (l < Int.MIN_VALUE || l > Int.MAX_VALUE) fail("number does not fit in an Int: $l")
        return l.toInt()
    }

    /** Skips the next value (including an entire nested structure). */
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
                JsonToken.END_DOCUMENT -> fail("unexpected end of document")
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
        if (sb.isEmpty()) fail("unexpected character")
        return sb.toString()
    }

    private fun readString(): String {
        if (readByte() != '"'.code) fail("string expected")
        val raw = Buffer()
        var needsUnescape = false
        while (true) {
            val b = if (src.exhausted()) fail("string not terminated") else readByte()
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

/** Writes JSON without whitespace, like `android.util.JsonWriter` (without indentation). Non-finite numbers are not allowed. */
class JsonStreamWriter(private val out: BufferedSink) : AutoCloseable {
    private val stack = ArrayList<Char>() // 'o' or 'a'
    private val first = ArrayList<Boolean>()
    private var pendingName: String? = null

    private fun beforeValue() {
        val name = pendingName
        if (stack.isEmpty()) return
        val top = stack.size - 1
        if (!first[top]) out.writeUtf8(",")
        first[top] = false
        if (stack[top] == 'o') {
            requireNotNull(name) { "name missing" }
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
        require(!v.isNaN() && !v.isInfinite()) { "number must be finite: $v" }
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
