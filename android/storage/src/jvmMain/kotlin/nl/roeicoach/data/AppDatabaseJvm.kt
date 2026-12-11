package nl.roeicoach.data

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.Dispatchers
import okio.Path

/** JVM (only for tests and tooling): bundled SQLite, as on iOS. */
fun openAppDatabase(file: Path): AppDatabase = Room.databaseBuilder<AppDatabase>(name = file.toString())
    .setDriver(BundledSQLiteDriver())
    .setQueryCoroutineContext(Dispatchers.IO)
    .addMigrations(*Migrations.ALL)
    .build()

/** In-memory database for tests. */
fun inMemoryAppDatabase(): AppDatabase = Room.inMemoryDatabaseBuilder<AppDatabase>()
    .setDriver(BundledSQLiteDriver())
    .setQueryCoroutineContext(Dispatchers.IO)
    .build()
