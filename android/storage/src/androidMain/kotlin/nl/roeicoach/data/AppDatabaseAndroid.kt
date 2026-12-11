package nl.roeicoach.data

import android.content.Context
import androidx.room.Room
import okio.Path
import okio.Path.Companion.toOkioPath

/**
 * Android: the database stays on **framework SQLite** (Room's `SupportSQLite` route, so no `setDriver`): the same `roei-coach.db` in `Context.getDatabasePath`, the same SQLite version of the
 * device and the same migration path as before phase 9b-5. Room KMP does not change the files; the identity hash and the schema are identical (see `storage/schemas/.../7.json`).
 */
@Volatile private var instance: AppDatabase? = null
private val lock = Any()

fun AppDatabase.Companion.get(context: Context): AppDatabase = instance ?: synchronized(lock) {
    instance ?: Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, AppDatabase.NAME)
        .addMigrations(*Migrations.ALL)
        .build().also { instance = it }
}

/** In-memory database for tests. */
fun AppDatabase.Companion.inMemory(context: Context): AppDatabase = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()

/** The session folder of the app (`filesDir/sessions`) as an Okio path; the file names are the same as before phase 9b-5. */
fun sessionsRoot(context: Context): Path = context.filesDir.resolve("sessions").toOkioPath()

/** Folder with the sidecars and erg logs of the live recordings (`getExternalFilesDir/sidecars`); null if there is no external storage. */
fun sidecarRoot(context: Context): Path? = context.getExternalFilesDir(null)?.resolve("sidecars")?.toOkioPath()
