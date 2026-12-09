package nl.roeicoach.data

import kotlinx.cinterop.ExperimentalForeignApi
import okio.Path
import okio.Path.Companion.toPath
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSUserDomainMask

/** De map Application Support van de app (die iOS zo nodig aanmaakt); hier staan de database en de sessiemap. */
@OptIn(ExperimentalForeignApi::class)
fun appSupportDir(): Path {
    val url = NSFileManager.defaultManager.URLForDirectory(NSApplicationSupportDirectory, NSUserDomainMask, null, true, null)
    return requireNotNull(url?.path) { "Application Support niet beschikbaar" }.toPath()
}

/** iOS: de database `roei-coach.db` (gebundelde SQLite) in Application Support; zie [openAppDatabase] met een map voor de details. */
fun openAppDatabase(): AppDatabase = openAppDatabase(appSupportDir())

/** De sessiemap van de app: `<Application Support>/sessions` (de bestandsnamen daarin zijn dezelfde als op Android). */
fun sessionsRoot(dir: Path = appSupportDir()): Path = dir / "sessions"
