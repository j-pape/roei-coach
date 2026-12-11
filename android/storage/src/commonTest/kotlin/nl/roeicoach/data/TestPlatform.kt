package nl.roeicoach.data

import okio.FileSystem
import okio.Path

/** Per test platform (jvm and iOS simulator): a database file in `dir` with the bundled SQLite, as the app opens it on iOS. */
expect fun openTestDatabase(dir: Path): AppDatabase

/** A fresh, empty temporary folder on the real file system (cleaned up by the test itself). */
fun freshTempDir(name: String): Path {
    val dir = FileSystem.SYSTEM_TEMPORARY_DIRECTORY / "roei-coach-storage-test" / "$name-${kotlin.uuid.Uuid.random()}"
    FileSystem.SYSTEM.createDirectories(dir)
    return dir
}
