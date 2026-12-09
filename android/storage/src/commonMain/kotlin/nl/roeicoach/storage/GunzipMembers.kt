package nl.roeicoach.storage

import okio.Buffer
import okio.BufferedSource
import okio.Inflater
import okio.IOException
import okio.Source
import okio.Timeout
import okio.inflate

/**
 * Pakt aaneengesloten gzip-leden uit met alleen Okio (voor iOS; de JVM gebruikt `GZIPInputStream`, dat dit zelf kan). Okio's `GzipSource` leest één lid en leest daarbij vooruit in een
 * eigen buffer, waardoor het volgende lid verloren gaat (en het weigert na de staart nog bytes in de bron). Daarom lezen we de kop en de staart van elk lid zelf van de bron, en
 * geven we de deflate-data aan een `InflaterSource` over een bron die precies één byte per keer levert: de bron staat dan na het lid exact aan het begin van de staart. Langzamer
 * dan `GZIPInputStream`, maar de erg-log is klein (hooguit enkele MB). De CRC en de lengte in de staart worden niet gecontroleerd (de erg-log leest toch al tolerant).
 */
private class OneByteSource(private val src: BufferedSource) : Source {
    override fun read(sink: Buffer, byteCount: Long): Long {
        if (byteCount == 0L) return 0L
        if (src.exhausted()) return -1L
        sink.write(src, 1L)
        return 1L
    }
    override fun timeout(): Timeout = src.timeout()
    override fun close() {}
}

fun gunzipMembersOkio(source: BufferedSource): GunzipResult {
    val out = Buffer()
    var truncated = false
    try {
        while (!source.exhausted()) {
            if (source.readByte().toInt() and 0xFF != 0x1f || source.readByte().toInt() and 0xFF != 0x8b) throw IOException("geen gzip-lid")
            if (source.readByte().toInt() != 8) throw IOException("onbekende compressiemethode")
            val flags = source.readByte().toInt() and 0xFF
            source.skip(6) // mtime (4), xfl, os
            if (flags and 4 != 0) source.skip(source.readShortLe().toLong() and 0xFFFF) // FEXTRA
            if (flags and 8 != 0) source.skipPastZero() // FNAME
            if (flags and 16 != 0) source.skipPastZero() // FCOMMENT
            if (flags and 2 != 0) source.skip(2) // FHCRC
            val inflater = Inflater(true)
            try {
                val deflated = OneByteSource(source).inflate(inflater)
                val chunk = Buffer()
                while (true) {
                    val n = try { deflated.read(chunk, 8192L) } catch (e: IOException) { out.writeAll(chunk); throw e }
                    if (n < 0L) break
                    out.writeAll(chunk)
                }
            } finally {
                inflater.end()
            }
            source.skip(8) // staart: CRC-32 en lengte
        }
    } catch (_: IOException) { truncated = true }
    return GunzipResult(out.readByteArray(), truncated)
}

private fun BufferedSource.skipPastZero() {
    val i = indexOf(0)
    if (i < 0L) throw IOException("kop van het gzip-lid is afgebroken")
    skip(i + 1)
}
