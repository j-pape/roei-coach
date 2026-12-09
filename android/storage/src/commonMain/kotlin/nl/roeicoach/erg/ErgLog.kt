package nl.roeicoach.erg

import nl.roeicoach.core.erg.RawErgPacket
import nl.roeicoach.storage.gunzipTolerant
import okio.FileSystem
import okio.Path
import okio.buffer
import okio.use

/** Teruggelezen log: de kopregel (platte sleutels), de ruwe berichten, de notities en of het bestand netjes is afgesloten. */
class ErgLogContent(val header: Map<String, String>, val packets: List<RawErgPacket>, val notes: List<Pair<Long, String>>, val infos: List<Triple<Long, String, String>>, val complete: Boolean, val truncated: Boolean)

object ErgLog {
    /** Leest een log, ook als het bestand halverwege is afgebroken (geen gzip-staart, of een halve laatste regel): alles tot het laatste hele bericht komt terug. */
    fun read(fs: FileSystem, file: Path): ErgLogContent {
        val g = fs.source(file).buffer().use { gunzipTolerant(it) }
        val truncated = g.truncated
        val lines = g.bytes.decodeToString().split('\n')
        var header: Map<String, String> = emptyMap()
        val packets = ArrayList<RawErgPacket>()
        val notes = ArrayList<Pair<Long, String>>()
        val infos = ArrayList<Triple<Long, String, String>>()
        var complete = false
        for (l in lines) {
            val m = parseFlat(l) ?: continue // halve of beschadigde regel
            when (m["type"]) {
                "header" -> header = m
                "packet" -> packets += RawErgPacket(m["c"]!!.toInt(), unhex(m["d"] ?: ""), m["t"]!!.toLong())
                "note" -> notes += (m["t"]!!.toLong() to (m["text"] ?: ""))
                "info" -> infos += Triple(m["t"]!!.toLong(), m["key"] ?: "", m["value"] ?: "")
                "end" -> complete = true
            }
        }
        return ErgLogContent(header, packets, notes, infos, complete, truncated)
    }

    private fun digit(c: Char): Int = when (c) { in '0'..'9' -> c - '0'; in 'a'..'f' -> c - 'a' + 10; in 'A'..'F' -> c - 'A' + 10; else -> -1 }

    private fun unhex(s: String) = ByteArray(s.length / 2) { ((digit(s[2 * it]) shl 4) or digit(s[2 * it + 1])).toByte() }

    /**
     * Leest één regel van ons eigen formaat: een object met platte sleutels; een geneste "capabilities" wordt als `capabilities.<naam>` afgevlakt. Waarden komen als tekst terug
     * (strings zonder aanhalingstekens, `null` blijft "null"). Null bij een regel die niet volledig is.
     */
    fun parseFlat(line: String): Map<String, String>? {
        val out = LinkedHashMap<String, String>()
        var i = 0
        val n = line.length
        fun ws() { while (i < n && line[i].isWhitespace()) i++ }
        fun str(): String? {
            if (i >= n || line[i] != '"') return null
            i++
            val sb = StringBuilder()
            while (i < n) {
                val c = line[i++]
                if (c == '"') return sb.toString()
                if (c == '\\') {
                    if (i >= n) return null
                    when (val e = line[i++]) {
                        'n' -> sb.append('\n'); 'r' -> sb.append('\r'); 't' -> sb.append('\t')
                        'u' -> { if (i + 4 > n) return null; sb.append(line.substring(i, i + 4).toInt(16).toChar()); i += 4 }
                        else -> sb.append(e)
                    }
                } else sb.append(c)
            }
            return null
        }
        fun obj(prefix: String): Boolean {
            ws(); if (i >= n || line[i] != '{') return false
            i++; ws()
            if (i < n && line[i] == '}') { i++; return true }
            while (true) {
                ws(); val k = str() ?: return false
                ws(); if (i >= n || line[i] != ':') return false
                i++; ws()
                if (i >= n) return false
                if (line[i] == '{') { if (!obj("$prefix$k.")) return false }
                else if (line[i] == '"') out[prefix + k] = str() ?: return false
                else { val s = i; while (i < n && line[i] != ',' && line[i] != '}') i++; if (i >= n) return false; out[prefix + k] = line.substring(s, i).trim() }
                ws(); if (i >= n) return false
                if (line[i] == ',') { i++; continue }
                if (line[i] == '}') { i++; return true }
                return false
            }
        }
        return if (obj("")) out else null
    }
}
