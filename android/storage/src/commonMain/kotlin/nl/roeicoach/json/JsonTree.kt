package nl.roeicoach.json

import okio.Buffer

/**
 * Kleine JSON-boom in common voor de korte JSON-teksten die in de database staan (kentallen, O-diagram, instellingen, erg-synchronisatie) en voor de drone-bestanden.
 * Deze klassen vervangen `org.json.JSONObject`/`JSONArray` en geven **dezelfde tekst** als de Android-implementatie van org.json (waar `:app` tot fase 9b-4 mee schreef):
 * sleutels in invoegvolgorde, geen witruimte, hele getallen zonder ".0" (`3.0` wordt `3`), `/` ontsnapt als `\/`, `-0.0` als `-0`. `JsonCompatTest` in `:app` vergelijkt
 * dit tegen de echte Android-klassen. Lezen is soepel zoals org.json (getallen en tekst worden zo nodig omgezet).
 */
class JsonException(message: String) : RuntimeException(message)

/** De JSON-`null` (zoals `JSONObject.NULL`): bij `put` met de waarde `null` zelf verdwijnt de sleutel, net als in org.json. */
object JsonNull { override fun toString() = "null" }

private fun numberToString(d: Double): String {
    if (d.isNaN() || d.isInfinite()) throw JsonException("JSON staat geen NaN of oneindig toe: $d")
    if (d.toBits() == (-0.0).toBits()) return "-0"
    val l = d.toLong()
    return if (d == l.toDouble()) l.toString() else d.toString()
}

private fun quote(s: String, sb: StringBuilder) {
    sb.append('"')
    for (c in s) when (c) {
        '"', '\\', '/' -> sb.append('\\').append(c)
        '\t' -> sb.append("\\t"); '\b' -> sb.append("\\b"); '\n' -> sb.append("\\n"); '\r' -> sb.append("\\r"); '\u000C' -> sb.append("\\f")
        else -> if (c.code <= 0x1F) {
            val h = "0123456789abcdef"
            sb.append("\\u").append(h[(c.code shr 12) and 15]).append(h[(c.code shr 8) and 15]).append(h[(c.code shr 4) and 15]).append(h[c.code and 15])
        } else sb.append(c)
    }
    sb.append('"')
}

private fun write(v: Any?, sb: StringBuilder) {
    when (v) {
        null, JsonNull -> sb.append("null")
        is JsonObj -> v.writeTo(sb)
        is JsonArr -> v.writeTo(sb)
        is String -> quote(v, sb)
        is Boolean -> sb.append(v.toString())
        is Double -> sb.append(numberToString(v))
        is Float -> sb.append(numberToString(v.toDouble()))
        is Int -> sb.append(v.toString())
        is Long -> sb.append(v.toString())
        is Number -> sb.append(numberToString(v.toDouble()))
        else -> quote(v.toString(), sb)
    }
}

private fun toDouble(v: Any?): Double? = when (v) {
    is Double -> v
    is Number -> v.toDouble()
    is String -> v.toDoubleOrNull()
    else -> null
}

private fun toLong(v: Any?): Long? = when (v) {
    is Long -> v
    is Int -> v.toLong()
    is Number -> v.toLong()
    is String -> v.toDoubleOrNull()?.toLong()
    else -> null
}

private fun toBool(v: Any?): Boolean? = when (v) {
    is Boolean -> v
    is String -> when (v.lowercase()) { "true" -> true; "false" -> false; else -> null }
    else -> null
}

private fun toText(v: Any?): String? = when (v) {
    null -> null
    is String -> v
    is Double -> v.toString()
    else -> v.toString()
}

class JsonObj() {
    internal val map = LinkedHashMap<String, Any?>()

    constructor(text: String) : this() {
        val v = parseJson(text)
        if (v !is JsonObj) throw JsonException("geen object: $text")
        map.putAll(v.map)
    }

    /** `null` haalt de sleutel weg (zoals org.json); gebruik [JsonNull] voor een echte `null` in de uitvoer. */
    fun put(name: String, value: Any?): JsonObj { if (value == null) map.remove(name) else map[name] = value; return this }
    fun put(name: String, value: Int): JsonObj { map[name] = value.toLong(); return this }
    fun put(name: String, value: Long): JsonObj { map[name] = value; return this }
    fun put(name: String, value: Boolean): JsonObj { map[name] = value; return this }
    fun put(name: String, value: Double): JsonObj {
        if (value.isNaN() || value.isInfinite()) throw JsonException("JSON staat geen NaN of oneindig toe: $value")
        map[name] = value; return this
    }

    fun has(name: String) = map.containsKey(name)
    fun isNull(name: String): Boolean { val v = map[name]; return v == null || v === JsonNull }
    fun length() = map.size
    fun keys(): List<String> = map.keys.toList()

    private fun need(name: String): Any? = map[name] ?: throw JsonException("ontbrekende waarde voor $name")

    fun getString(name: String): String = toText(need(name)) ?: throw JsonException("geen tekst: $name")
    fun getInt(name: String): Int = (toLong(need(name)) ?: throw JsonException("geen getal: $name")).toInt()
    fun getLong(name: String): Long = toLong(need(name)) ?: throw JsonException("geen getal: $name")
    fun getDouble(name: String): Double = toDouble(need(name)) ?: throw JsonException("geen getal: $name")
    fun getBoolean(name: String): Boolean = toBool(need(name)) ?: throw JsonException("geen waarheidswaarde: $name")
    fun getJSONObject(name: String): JsonObj = need(name) as? JsonObj ?: throw JsonException("geen object: $name")
    fun getJSONArray(name: String): JsonArr = need(name) as? JsonArr ?: throw JsonException("geen lijst: $name")

    fun optString(name: String, fallback: String = ""): String = toText(map[name]) ?: fallback
    fun optInt(name: String, fallback: Int = 0): Int = toLong(map[name])?.toInt() ?: fallback
    fun optLong(name: String, fallback: Long = 0): Long = toLong(map[name]) ?: fallback
    fun optDouble(name: String, fallback: Double = Double.NaN): Double = toDouble(map[name]) ?: fallback
    fun optBoolean(name: String, fallback: Boolean = false): Boolean = toBool(map[name]) ?: fallback
    fun optJSONObject(name: String): JsonObj? = map[name] as? JsonObj
    fun optJSONArray(name: String): JsonArr? = map[name] as? JsonArr

    internal fun writeTo(sb: StringBuilder) {
        sb.append('{')
        var first = true
        for ((k, v) in map) {
            if (!first) sb.append(',')
            first = false
            quote(k, sb); sb.append(':'); write(v, sb)
        }
        sb.append('}')
    }

    override fun toString(): String = StringBuilder().also { writeTo(it) }.toString()

    companion object { val NULL = JsonNull }
}

class JsonArr() {
    internal val list = ArrayList<Any?>()

    constructor(text: String) : this() {
        val v = parseJson(text)
        if (v !is JsonArr) throw JsonException("geen lijst: $text")
        list.addAll(v.list)
    }

    constructor(items: Collection<*>) : this() { list.addAll(items) }

    fun put(value: Any?): JsonArr { list.add(value); return this }
    fun put(value: Int): JsonArr { list.add(value.toLong()); return this }
    fun put(value: Long): JsonArr { list.add(value); return this }
    fun put(value: Boolean): JsonArr { list.add(value); return this }
    fun put(value: Double): JsonArr {
        if (value.isNaN() || value.isInfinite()) throw JsonException("JSON staat geen NaN of oneindig toe: $value")
        list.add(value); return this
    }

    fun length() = list.size
    fun isNull(i: Int): Boolean { val v = list.getOrNull(i); return v == null || v === JsonNull }

    private fun at(i: Int): Any? = list.getOrNull(i) ?: throw JsonException("ontbrekende waarde op $i")

    fun getString(i: Int): String = toText(at(i)) ?: throw JsonException("geen tekst op $i")
    fun getInt(i: Int): Int = (toLong(at(i)) ?: throw JsonException("geen getal op $i")).toInt()
    fun getLong(i: Int): Long = toLong(at(i)) ?: throw JsonException("geen getal op $i")
    fun getDouble(i: Int): Double = toDouble(at(i)) ?: throw JsonException("geen getal op $i")
    fun getJSONObject(i: Int): JsonObj = at(i) as? JsonObj ?: throw JsonException("geen object op $i")
    fun getJSONArray(i: Int): JsonArr = at(i) as? JsonArr ?: throw JsonException("geen lijst op $i")

    internal fun writeTo(sb: StringBuilder) {
        sb.append('[')
        for (i in list.indices) { if (i > 0) sb.append(','); write(list[i], sb) }
        sb.append(']')
    }

    override fun toString(): String = StringBuilder().also { writeTo(it) }.toString()
}

/** Leest een JSON-tekst in een [JsonObj]/[JsonArr]/waarde. Gehele getallen komen als `Long`, de rest als `Double`. */
fun parseJson(text: String): Any? {
    val p = JsonPull(Buffer().writeUtf8(text))
    val v = readValue(p)
    return v
}

private fun readValue(p: JsonPull): Any? = when (p.peek()) {
    JsonToken.BEGIN_OBJECT -> {
        val o = JsonObj()
        p.beginObject()
        while (p.hasNext()) { val n = p.nextName(); o.map[n] = readValue(p) }
        p.endObject()
        o
    }
    JsonToken.BEGIN_ARRAY -> {
        val a = JsonArr()
        p.beginArray()
        while (p.hasNext()) a.list.add(readValue(p))
        p.endArray()
        a
    }
    JsonToken.STRING -> p.nextString()
    JsonToken.BOOLEAN -> p.nextBoolean()
    JsonToken.NULL -> { p.nextNull(); JsonNull }
    JsonToken.NUMBER -> {
        val s = p.nextString()
        s.toLongOrNull() ?: s.toDoubleOrNull() ?: throw JsonException("geen getal: $s")
    }
    else -> throw JsonException("onverwacht JSON-token")
}
