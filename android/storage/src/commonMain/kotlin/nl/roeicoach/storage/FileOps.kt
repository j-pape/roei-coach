package nl.roeicoach.storage

import okio.BufferedSink
import okio.BufferedSource
import okio.FileSystem
import okio.GzipSink
import okio.GzipSource
import okio.Path
import okio.Path.Companion.toPath
import okio.buffer
import okio.use

/**
 * File operations on Okio for the storage layer (common). Writing goes through a temporary file (`<name>.tmp`) and a rename, so that an interrupted write never leaves a
 * half file under the real name; the parent directory is created if needed.
 */
fun FileSystem.writeAtomic(path: Path, write: (BufferedSink) -> Unit) {
    path.parent?.let { createDirectories(it) }
    val tmp = path.parent?.resolve(path.name + ".tmp") ?: (path.name + ".tmp").toPath()
    sink(tmp).buffer().use(write)
    atomicMove(tmp, path)
}

/** Like [writeAtomic], but the content is written as gzip (one member). */
fun FileSystem.writeGzipAtomic(path: Path, write: (BufferedSink) -> Unit) = writeAtomic(path) { raw ->
    val gz = GzipSink(raw).buffer()
    write(gz)
    gz.close() // writes the gzip trailer and also closes `raw`
}

/** Reads a gzip file (one member) and passes the decompressed stream to `read`. */
fun <T> FileSystem.readGzip(path: Path, read: (BufferedSource) -> T): T = source(path).buffer().use { raw -> GzipSource(raw).buffer().use(read) }

/** All bytes of a file. */
fun FileSystem.readBytes(path: Path): ByteArray = source(path).buffer().use { it.readByteArray() }

/** Writes bytes to a file (the directory is created), not atomically; for small files such as a thumbnail. */
fun FileSystem.writeBytes(path: Path, bytes: ByteArray) {
    path.parent?.let { createDirectories(it) }
    sink(path).buffer().use { it.write(bytes) }
}

/**
 * Decompresses a gzip file that may consist of **concatenated members** and may be truncated (the erg log, see `ErgRecorder`): returns everything that could be read and whether the end was missing.
 * Per platform: JVM/Android with `GZIPInputStream` (can do this by itself), iOS with Okio's `GzipSource` per member.
 */
class GunzipResult(val bytes: ByteArray, val truncated: Boolean)

expect fun gunzipTolerant(source: BufferedSource): GunzipResult
