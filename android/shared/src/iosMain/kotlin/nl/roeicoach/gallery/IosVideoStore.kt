package nl.roeicoach.gallery

import kotlinx.cinterop.ExperimentalForeignApi
import nl.roeicoach.data.SessionStore
import nl.roeicoach.data.appSupportDir
import platform.Foundation.NSFileManager
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.stringWithContentsOfFile
import platform.Foundation.writeToFile

/**
 * Cleaning up the copies of chosen videos (`<Application Support>/videos`, see [copyPickedVideo]). A copy stays as long as a session refers to it
 * (the session plays the video); a copy that belongs to no session (not analysed, analysis aborted, session deleted) is removed.
 * The video the coach is working with right now ([active]) always stays.
 */
object IosVideoStore {
    /** Path of the video the gallery is working with now (chosen, not necessarily saved yet). */
    var active: String? = null

    private fun namesDir() = appSupportDir().toString() + "/video-names"

    /** Stores the display name (the original name) of the copy at [videoPath], next to the copies, in `video-names/<file name of the copy>.txt`; the copy's own path stays as it was. */
    @OptIn(ExperimentalForeignApi::class)
    fun setName(videoPath: String, name: String) {
        val fm = NSFileManager.defaultManager
        fm.createDirectoryAtPath(namesDir(), withIntermediateDirectories = true, attributes = null, error = null)
        @Suppress("CAST_NEVER_SUCCEEDS")
        (name as NSString).writeToFile("${namesDir()}/${videoPath.substringAfterLast('/')}.txt", atomically = true, encoding = NSUTF8StringEncoding, error = null)
    }

    /** The display name of a copy, or null if none was stored (older copies, the CI demos): callers then fall back to the file name. */
    @OptIn(ExperimentalForeignApi::class)
    fun nameFor(uri: String): String? {
        val file = resolveIosVideoPath(uri).substringAfterLast('/')
        return NSString.stringWithContentsOfFile("${namesDir()}/$file.txt", NSUTF8StringEncoding, null)?.trim()?.takeIf { it.isNotEmpty() }
    }

    /** Removes the copies without a session. Returns (removed, kept). */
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
            if (path in used || path == keep) kept++ else if (fm.removeItemAtPath(path, null)) { removed++; fm.removeItemAtPath("${namesDir()}/$n.txt", null) }
        }
        // names whose copy no longer exists
        val present = names.toSet()
        for (n in (fm.contentsOfDirectoryAtPath(namesDir(), null) ?: emptyList<Any?>()).mapNotNull { it as? String }) {
            if (n.removeSuffix(".txt") !in present) fm.removeItemAtPath("${namesDir()}/$n", null)
        }
        return removed to kept
    }
}
