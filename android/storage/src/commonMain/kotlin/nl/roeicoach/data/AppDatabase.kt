package nl.roeicoach.data

import androidx.room.ConstructedBy
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.RoomDatabaseConstructor
import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

/**
 * De lokale database (Room KMP/SQLite): sessies en hun halen. Versie 7. Het schema wordt bij elke build geëxporteerd naar `storage/schemas/` (onder versiebeheer),
 * zodat een migratie tegen het vorige schema te testen is. Een schemawijziging gaat als volgt: verhoog `version`, voeg een `Migration(n, n+1)` toe
 * aan [Migrations.ALL] en bouw opnieuw (het nieuwe schemabestand komt erbij). Eerdere analyses (van voor fase 4) staan alleen in het geheugen en worden niet gemigreerd.
 *
 * Een database maken: Android `AppDatabase.get(context)` (androidMain; framework-SQLite, het bestaande databasebestand `roei-coach.db`), iOS `openAppDatabase()`
 * (gebundelde SQLite in Application Support), tests `AppDatabase.inMemory(...)` (Android) of `inMemoryAppDatabase()` (jvm/iOS).
 */
@Database(entities = [SessionEntity::class, StrokeEntity::class, SeatEntity::class, ErgStrokeEntity::class], version = 7, exportSchema = true)
@ConstructedBy(AppDatabaseConstructor::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun sessions(): SessionDao

    companion object {
        const val NAME = "roei-coach.db"
    }
}

/** Room genereert de `actual` per platform (KSP); nodig omdat Room KMP de database niet via reflectie maakt. */
@Suppress("KotlinNoActualForExpect")
expect object AppDatabaseConstructor : RoomDatabaseConstructor<AppDatabase> {
    override fun initialize(): AppDatabase
}

/** Migraties tussen schemaversies. */
object Migrations {
    /** 1 -> 2 (v0.4.1): de coach kan kiezen welke halen in het gemiddelde zitten; null = automatisch. */
    val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(connection: SQLiteConnection) {
            connection.execSQL("ALTER TABLE `sessions` ADD COLUMN `selectionJson` TEXT")
        }
    }
    /** 2 -> 3 (v0.5.0): ploegsessies: `sessions.boatType` en de tabel `seats` (een rij per plaats, een eigen ruw bestand per plaats behalve de slag). */
    val MIGRATION_2_3 = object : Migration(2, 3) {
        override fun migrate(connection: SQLiteConnection) {
            connection.execSQL("ALTER TABLE `sessions` ADD COLUMN `boatType` TEXT")
            connection.execSQL(
                "CREATE TABLE IF NOT EXISTS `seats` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `sessionId` INTEGER NOT NULL, `seat` INTEGER NOT NULL, `label` TEXT NOT NULL, " +
                    "`rawFile` TEXT NOT NULL, `direction` INTEGER NOT NULL, `vetoed` INTEGER NOT NULL, `missing` INTEGER NOT NULL, `detectedFraction` REAL NOT NULL, " +
                    "FOREIGN KEY(`sessionId`) REFERENCES `sessions`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            )
            connection.execSQL("CREATE INDEX IF NOT EXISTS `index_seats_sessionId` ON `seats` (`sessionId`)")
        }
    }
    /** 3 -> 4 (v0.5.1): boordroeien: de kant van de riem per plaats (`seats.oarSide`; bestaande plaatsen zijn skullen: "none"). */
    val MIGRATION_3_4 = object : Migration(3, 4) {
        override fun migrate(connection: SQLiteConnection) {
            connection.execSQL("ALTER TABLE `seats` ADD COLUMN `oarSide` TEXT NOT NULL DEFAULT 'none'")
        }
    }
    /** 4 -> 5 (v0.6.0): de kijkhoek per sessie (`sessions.viewMode`): bestaande sessies zijn zijaanzicht; drone-sessies (bovenaanzicht) zijn nieuw. */
    val MIGRATION_4_5 = object : Migration(4, 5) {
        override fun migrate(connection: SQLiteConnection) {
            connection.execSQL("ALTER TABLE `sessions` ADD COLUMN `viewMode` TEXT NOT NULL DEFAULT 'zijaanzicht'")
        }
    }
    /**
     * 5 -> 6 (Ergometer-stand, stap D): de erg-velden van de sessie (`sessions.erg*`; bestaande sessies hebben er geen: null, schuif 0, versie 0) en de tabel `erg_strokes`
     * (een rij per haal van de ergometer).
     */
    val MIGRATION_5_6 = object : Migration(5, 6) {
        override fun migrate(connection: SQLiteConnection) {
            connection.execSQL("ALTER TABLE `sessions` ADD COLUMN `ergKind` TEXT")
            connection.execSQL("ALTER TABLE `sessions` ADD COLUMN `ergName` TEXT")
            connection.execSQL("ALTER TABLE `sessions` ADD COLUMN `ergFirmware` TEXT")
            connection.execSQL("ALTER TABLE `sessions` ADD COLUMN `ergSyncMode` TEXT")
            connection.execSQL("ALTER TABLE `sessions` ADD COLUMN `ergSyncJson` TEXT")
            connection.execSQL("ALTER TABLE `sessions` ADD COLUMN `ergManualMs` REAL NOT NULL DEFAULT 0")
            connection.execSQL("ALTER TABLE `sessions` ADD COLUMN `ergFile` TEXT")
            connection.execSQL("ALTER TABLE `sessions` ADD COLUMN `ergAnalysisVersion` INTEGER NOT NULL DEFAULT 0")
            connection.execSQL(
                "CREATE TABLE IF NOT EXISTS `erg_strokes` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `sessionId` INTEGER NOT NULL, `idx` INTEGER NOT NULL, `strokeCount` INTEGER, " +
                    "`phoneNanos` INTEGER NOT NULL, `pmTimeSec` REAL, `driveTimeSec` REAL, `recoveryTimeSec` REAL, `driveLengthM` REAL, `strokeDistanceM` REAL, `peakForceN` REAL, `avgForceN` REAL, " +
                    "`workJ` REAL, `powerW` INTEGER, `splitSec500` REAL, `spm` REAL, `heartRate` INTEGER, `dragFactor` INTEGER, `anomalies` TEXT NOT NULL, `videoStartSec` REAL, `videoStrokeIdx` INTEGER, " +
                    "`curveJson` TEXT, FOREIGN KEY(`sessionId`) REFERENCES `sessions`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            )
            connection.execSQL("CREATE INDEX IF NOT EXISTS `index_erg_strokes_sessionId` ON `erg_strokes` (`sessionId`)")
        }
    }
    /** 6 -> 7 (0.8.0): `sessions.analysisState`: "pending" = Live-/erg-opname die nog niet geanalyseerd is; bestaande sessies zijn "done". */
    val MIGRATION_6_7 = object : Migration(6, 7) {
        override fun migrate(connection: SQLiteConnection) {
            connection.execSQL("ALTER TABLE `sessions` ADD COLUMN `analysisState` TEXT NOT NULL DEFAULT 'done'")
        }
    }
    val ALL: Array<Migration> = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
}
