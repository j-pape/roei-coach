package nl.roeicoach.data

import okio.FileSystem
import okio.Path

/** Per testplatform (jvm en iOS-simulator): een databasebestand in `dir` met de gebundelde SQLite, zoals de app op iOS het opent. */
expect fun openTestDatabase(dir: Path): AppDatabase

/** Een verse, lege tijdelijke map op het echte bestandssysteem (wordt door de test zelf opgeruimd). */
fun freshTempDir(name: String): Path {
    val dir = FileSystem.SYSTEM_TEMPORARY_DIRECTORY / "roei-coach-storage-test" / "$name-${kotlin.uuid.Uuid.random()}"
    FileSystem.SYSTEM.createDirectories(dir)
    return dir
}
