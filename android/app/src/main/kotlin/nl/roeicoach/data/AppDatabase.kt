package nl.roeicoach.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration

/**
 * De lokale database (Room/SQLite): sessies en hun halen. Versie 5. Het schema wordt bij elke build geëxporteerd naar `app/schemas/` (in git),
 * zodat een migratie tegen het vorige schema te testen is. Een schemawijziging gaat als volgt: verhoog `version`, voeg een `Migration(n, n+1)` toe
 * aan [Migrations.ALL] en bouw opnieuw (het nieuwe schemabestand komt erbij). Eerdere analyses (van voor fase 4) staan alleen in het geheugen en worden niet gemigreerd.
 */
@Database(entities = [SessionEntity::class, StrokeEntity::class, SeatEntity::class], version = 5, exportSchema = true)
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
    /** 2 -> 3 (v0.5.0): ploegsessies: `sessions.boatType` en de tabel `seats` (een rij per plaats, een eigen ruw bestand per plaats behalve de slag). */
    val MIGRATION_2_3 = object : Migration(2, 3) {
        override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `sessions` ADD COLUMN `boatType` TEXT")
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `seats` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `sessionId` INTEGER NOT NULL, `seat` INTEGER NOT NULL, `label` TEXT NOT NULL, " +
                    "`rawFile` TEXT NOT NULL, `direction` INTEGER NOT NULL, `vetoed` INTEGER NOT NULL, `missing` INTEGER NOT NULL, `detectedFraction` REAL NOT NULL, " +
                    "FOREIGN KEY(`sessionId`) REFERENCES `sessions`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_seats_sessionId` ON `seats` (`sessionId`)")
        }
    }
    /** 3 -> 4 (v0.5.1): boordroeien: de kant van de riem per plaats (`seats.oarSide`; bestaande plaatsen zijn skullen: "none"). */
    val MIGRATION_3_4 = object : Migration(3, 4) {
        override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `seats` ADD COLUMN `oarSide` TEXT NOT NULL DEFAULT 'none'")
        }
    }
    /** 4 -> 5 (v0.6.0): de kijkhoek per sessie (`sessions.viewMode`): bestaande sessies zijn zijaanzicht; drone-sessies (bovenaanzicht) zijn nieuw. */
    val MIGRATION_4_5 = object : Migration(4, 5) {
        override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `sessions` ADD COLUMN `viewMode` TEXT NOT NULL DEFAULT 'zijaanzicht'")
        }
    }
    val ALL: Array<Migration> = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
}
