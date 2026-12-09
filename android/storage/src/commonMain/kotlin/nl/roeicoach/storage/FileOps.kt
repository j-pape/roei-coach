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
 * Bestandsbewerkingen op Okio voor de opslaglaag (common). Schrijven gaat via een tijdelijk bestand (`<naam>.tmp`) en een hernoeming, zodat een onderbroken schrijfactie nooit een
 * half bestand achterlaat onder de echte naam; de bovenliggende map wordt zo nodig gemaakt.
 */
fun FileSystem.writeAtomic(path: Path, write: (BufferedSink) -> Unit) {
    path.parent?.let { createDirectories(it) }
    val tmp = path.parent?.resolve(path.name + ".tmp") ?: (path.name + ".tmp").toPath()
    sink(tmp).buffer().use(write)
    atomicMove(tmp, path)
}

/** Als [writeAtomic], maar de inhoud wordt als gzip (één lid) weggeschreven. */
fun FileSystem.writeGzipAtomic(path: Path, write: (BufferedSink) -> Unit) = writeAtomic(path) { raw ->
    val gz = GzipSink(raw).buffer()
    write(gz)
    gz.close() // schrijft de gzip-staart en sluit ook `raw`
}

/** Leest een gzip-bestand (één lid) en geeft de uitgepakte stroom aan `read`. */
fun <T> FileSystem.readGzip(path: Path, read: (BufferedSource) -> T): T = source(path).buffer().use { raw -> GzipSource(raw).buffer().use(read) }

/** Alle bytes van een bestand. */
fun FileSystem.readBytes(path: Path): ByteArray = source(path).buffer().use { it.readByteArray() }

/** Schrijft bytes naar een bestand (de map wordt gemaakt), niet atomair; voor kleine bestanden zoals een miniatuur. */
fun FileSystem.writeBytes(path: Path, bytes: ByteArray) {
    path.parent?.let { createDirectories(it) }
    sink(path).buffer().use { it.write(bytes) }
}

/**
 * Pakt een gzip-bestand uit dat uit **aaneengesloten leden** mag bestaan en mag zijn afgebroken (de erg-log, zie `ErgRecorder`): geeft alles wat te lezen was en of het einde ontbrak.
 * Per platform: JVM/Android met `GZIPInputStream` (kan dit van zichzelf), iOS met Okio's `GzipSource` per lid.
 */
class GunzipResult(val bytes: ByteArray, val truncated: Boolean)

expect fun gunzipTolerant(source: BufferedSource): GunzipResult
