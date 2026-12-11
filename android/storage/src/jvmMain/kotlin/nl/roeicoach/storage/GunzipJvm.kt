package nl.roeicoach.storage

import okio.BufferedSource
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.GZIPInputStream

actual fun gunzipTolerant(source: BufferedSource): GunzipResult {
    var truncated = false
    // read bytes ourselves: a BufferedReader loses the last (already unpacked) chunk at a truncated end
    val raw = ByteArrayOutputStream()
    try {
        GZIPInputStream(source.inputStream()).use { gz ->
            val buf = ByteArray(8192)
            while (true) { val n = gz.read(buf); if (n < 0) break; raw.write(buf, 0, n) }
        }
    } catch (_: IOException) { truncated = true } // EOFException = truncated end
    return GunzipResult(raw.toByteArray(), truncated)
}
