package nl.roeicoach.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration

/**
 * De lokale database (Room/SQLite): sessies en hun halen. Versie 2. Het schema wordt bij elke build geëxporteerd naar `app/schemas/` (in git),
 * zodat een migratie tegen het vorige schema te testen is. Een schemawijziging gaat als volgt: verhoog `version`, voeg een `Migration(n, n+1)` toe
 * aan [Migrations.ALL] en bouw opnieuw (het nieuwe schemabestand komt erbij). Eerdere analyses (van voor fase 4) staan alleen in het geheugen en worden niet gemigreerd.
 */
@Database(entities = [SessionEntity::class, StrokeEntity::class], version = 2, exportSchema = true)
abstract class AppDatabase : RoomDatabase() {
    abstract fun sessions(): SessionDao

    companion object {
        const val NAME = "roei-coach.db"
        @Volatile private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, NAME)
                .addMigrations(*Migrations.ALL)
                .build().also { instance = it }
        }

        /** In-memory database voor tests. */
        fun inMemory(context: Context): AppDatabase = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
    }
}

/** Migraties tussen schemaversies. */
object Migrations {
    /** 1 -> 2 (v0.4.1): de coach kan kiezen welke halen in het gemiddelde zitten; null = automatisch. */
    val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `sessions` ADD COLUMN `selectionJson` TEXT")
        }
    }
    val ALL: Array<Migration> = arrayOf(MIGRATION_1_2)
}
