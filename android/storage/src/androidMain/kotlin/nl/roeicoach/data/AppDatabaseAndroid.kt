package nl.roeicoach.data

import android.content.Context
import androidx.room.Room
import okio.Path
import okio.Path.Companion.toOkioPath

/**
 * Android: de database blijft op **framework-SQLite** (de `SupportSQLite`-route van Room, dus geen `setDriver`): hetzelfde `roei-coach.db` in `Context.getDatabasePath`, dezelfde SQLite-versie van het
 * toestel en dezelfde migratiepad als vóór fase 9b-5. Room KMP wijzigt de bestanden niet; de identity-hash en het schema zijn gelijk (zie `storage/schemas/.../7.json`).
 */
@Volatile private var instance: AppDatabase? = null
private val lock = Any()

fun AppDatabase.Companion.get(context: Context): AppDatabase = instance ?: synchronized(lock) {
    instance ?: Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, AppDatabase.NAME)
        .addMigrations(*Migrations.ALL)
        .build().also { instance = it }
}

/** In-memory database voor tests. */
fun AppDatabase.Companion.inMemory(context: Context): AppDatabase = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()

/** De sessiemap van de app (`filesDir/sessions`) als Okio-pad; de bestandsnamen zijn dezelfde als vóór fase 9b-5. */
fun sessionsRoot(context: Context): Path = context.filesDir.resolve("sessions").toOkioPath()

/** Map met de zijsporen en erg-logs van de live-opnames (`getExternalFilesDir/sidecars`); null als er geen externe opslag is. */
fun sidecarRoot(context: Context): Path? = context.getExternalFilesDir(null)?.resolve("sidecars")?.toOkioPath()
