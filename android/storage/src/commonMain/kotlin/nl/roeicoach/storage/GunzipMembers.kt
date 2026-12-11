package nl.roeicoach.storage

import okio.Buffer
import okio.BufferedSource
import okio.Inflater
import okio.IOException
import okio.Source
import okio.Timeout
import okio.inflate

/**
 * Unpacks concatenated gzip members with Okio only (for iOS; the JVM uses `GZIPInputStream`, which can do this itself). Okio's `GzipSource` reads one member and reads ahead into an
 * own buffer while doing so, so the next member is lost (and it refuses further bytes in the source after the trailer). So we read the header and trailer of each member ourselves from the source, and
 * hand the deflate data to an `InflaterSource` over a source that supplies exactly one byte at a time: the source then sits exactly at the start of the trailer after the member. Slower
 * than `GZIPInputStream`, but the erg log is small (at most a few MB). The CRC and the length in the trailer are not checked (the erg log is already read tolerantly).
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
            if (source.readByte().toInt() and 0xFF != 0x1f || source.readByte().toInt() and 0xFF != 0x8b) throw IOException("not a gzip member")
            if (source.readByte().toInt() != 8) throw IOException("unknown compression method")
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
            source.skip(8) // trailer: CRC-32 and length
        }
    } catch (_: IOException) { truncated = true }
    return GunzipResult(out.readByteArray(), truncated)
}

private fun BufferedSource.skipPastZero() {
    val i = indexOf(0)
    if (i < 0L) throw IOException("gzip member header is cut off")
    skip(i + 1)
}
