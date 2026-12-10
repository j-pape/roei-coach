package nl.roeicoach.gallery

import kotlinx.cinterop.ExperimentalForeignApi
import nl.roeicoach.data.SessionStore
import nl.roeicoach.data.appSupportDir
import platform.Foundation.NSFileManager

/**
 * Opruimen van de gekozen-videokopieën (`<Application Support>/videos`, zie [copyPickedVideo]). Een kopie blijft staan zolang een sessie ernaar verwijst
 * (de sessie speelt de video af); een kopie waar geen sessie bij hoort (niet geanalyseerd, analyse afgebroken, sessie verwijderd) wordt weggehaald.
 * De video waarmee de coach nu bezig is ([active]) blijft altijd staan.
 */
object IosVideoStore {
    /** Pad van de video waarmee de galerij nu bezig is (gekozen, nog niet per se bewaard). */
    var active: String? = null

    /** Verwijdert de kopieën zonder sessie. Geeft (verwijderd, bewaard). */
    @OptIn(ExperimentalForeignApi::class)
    suspend fun cleanup(store: SessionStore): Pair<Int, Int> {
        val dir = appSupportDir().toString() + "/videos"
        val fm = NSFileManager.defaultManager
        val names = (fm.contentsOfDirectoryAtPath(dir, null) ?: return 0 to 0).mapNotNull { it as? String }
        val used = store.list().map { resolveIosVideoPath(it.videoUri) }.toSet()
        val keep = active?.let { resolveIosVideoPath(it) }
        var removed = 0
        var kept = 0
        for (n in names) {
            val path = "$dir/$n"
            if (path in used || path == keep) kept++ else if (fm.removeItemAtPath(path, null)) removed++
        }
        return removed to kept
    }
}
