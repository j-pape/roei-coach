package nl.roeicoach.data

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import okio.FileSystem
import okio.Path

/**
 * Native (iOS, and linuxX64 for the tests on Linux): bundled SQLite (`BundledSQLiteDriver`, the same SQLite on every device), database file `roei-coach.db` (the same name as on
 * Android) in `dir`; the directory is created if needed. On iOS [openAppDatabase] (without argument, iosMain) calls this with the Application Support directory.
 */
fun openAppDatabase(dir: Path): AppDatabase {
    FileSystem.SYSTEM.createDirectories(dir)
    return Room.databaseBuilder<AppDatabase>(name = (dir / AppDatabase.NAME).toString())
        .setDriver(BundledSQLiteDriver())
        .setQueryCoroutineContext(Dispatchers.IO)
        .addMigrations(*Migrations.ALL)
        .build()
}

/** In-memory database for tests. */
fun inMemoryAppDatabase(): AppDatabase = Room.inMemoryDatabaseBuilder<AppDatabase>()
    .setDriver(BundledSQLiteDriver())
    .setQueryCoroutineContext(Dispatchers.IO)
    .build()
