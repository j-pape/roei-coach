package nl.roeicoach.data

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.Dispatchers
import okio.Path

/** JVM (alleen voor tests en gereedschap): gebundelde SQLite, zoals op iOS. */
fun openAppDatabase(file: Path): AppDatabase = Room.databaseBuilder<AppDatabase>(name = file.toString())
    .setDriver(BundledSQLiteDriver())
    .setQueryCoroutineContext(Dispatchers.IO)
    .addMigrations(*Migrations.ALL)
    .build()

/** In-memory database voor tests. */
fun inMemoryAppDatabase(): AppDatabase = Room.inMemoryDatabaseBuilder<AppDatabase>()
    .setDriver(BundledSQLiteDriver())
    .setQueryCoroutineContext(Dispatchers.IO)
    .build()
