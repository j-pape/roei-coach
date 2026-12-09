package nl.roeicoach.data

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import okio.FileSystem
import okio.Path

/**
 * Native (iOS, en linuxX64 voor de tests op Linux): gebundelde SQLite (`BundledSQLiteDriver`, dezelfde SQLite op elk toestel), databasebestand `roei-coach.db` (dezelfde naam als op
 * Android) in `dir`; de map wordt zo nodig gemaakt. Op iOS roept [openAppDatabase] (zonder argument, iosMain) dit aan met de map Application Support.
 */
fun openAppDatabase(dir: Path): AppDatabase {
    FileSystem.SYSTEM.createDirectories(dir)
    return Room.databaseBuilder<AppDatabase>(name = (dir / AppDatabase.NAME).toString())
        .setDriver(BundledSQLiteDriver())
        .setQueryCoroutineContext(Dispatchers.IO)
        .addMigrations(*Migrations.ALL)
        .build()
}

/** In-memory database voor tests. */
fun inMemoryAppDatabase(): AppDatabase = Room.inMemoryDatabaseBuilder<AppDatabase>()
    .setDriver(BundledSQLiteDriver())
    .setQueryCoroutineContext(Dispatchers.IO)
    .build()
