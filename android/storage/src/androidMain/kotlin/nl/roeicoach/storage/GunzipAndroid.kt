package nl.roeicoach.storage

import okio.BufferedSource
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.GZIPInputStream

// Zelfde als de jvm-versie (Android en jvm delen geen tussenliggende source set); GZIPInputStream leest aaneengesloten gzip-leden zelf.
actual fun gunzipTolerant(source: BufferedSource): GunzipResult {
    var truncated = false
    // bytes zelf lezen: een BufferedReader verliest bij het afgebroken einde de laatste (al uitgepakte) brok
    val raw = ByteArrayOutputStream()
    try {
        GZIPInputStream(source.inputStream()).use { gz ->
            val buf = ByteArray(8192)
            while (true) { val n = gz.read(buf); if (n < 0) break; raw.write(buf, 0, n) }
        }
    } catch (_: IOException) { truncated = true } // EOFException = afgebroken einde
    return GunzipResult(raw.toByteArray(), truncated)
}
