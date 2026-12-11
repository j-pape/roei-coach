package nl.roeicoach.gallery

import kotlinx.cinterop.ExperimentalForeignApi
import nl.roeicoach.data.SessionStore
import nl.roeicoach.data.appSupportDir
import platform.Foundation.NSFileManager

/**
 * Cleaning up the copies of chosen videos (`<Application Support>/videos`, see [copyPickedVideo]). A copy stays as long as a session refers to it
 * (the session plays the video); a copy that belongs to no session (not analysed, analysis aborted, session deleted) is removed.
 * The video the coach is working with right now ([active]) always stays.
 */
object IosVideoStore {
    /** Path of the video the gallery is working with now (chosen, not necessarily saved yet). */
    var active: String? = null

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
            if (path in used || path == keep) kept++ else if (fm.removeItemAtPath(path, null)) removed++
        }
        return removed to kept
    }
}
