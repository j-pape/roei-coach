package nl.roeicoach.data

import kotlinx.cinterop.ExperimentalForeignApi
import okio.Path
import okio.Path.Companion.toPath
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSUserDomainMask

/** The app's Application Support folder (which iOS creates if needed); the database and the session folder live here. */
@OptIn(ExperimentalForeignApi::class)
fun appSupportDir(): Path {
    val url = NSFileManager.defaultManager.URLForDirectory(NSApplicationSupportDirectory, NSUserDomainMask, null, true, null)
    return requireNotNull(url?.path) { "Application Support not available" }.toPath()
}

/** iOS: the database `roei-coach.db` (bundled SQLite) in Application Support; see [openAppDatabase] with a folder for the details. */
fun openAppDatabase(): AppDatabase = openAppDatabase(appSupportDir())

/** The app's session folder: `<Application Support>/sessions` (the file names in it are the same as on Android). */
fun sessionsRoot(dir: Path = appSupportDir()): Path = dir / "sessions"
