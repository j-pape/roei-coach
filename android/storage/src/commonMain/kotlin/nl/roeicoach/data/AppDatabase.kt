package nl.roeicoach.data

import androidx.room.ConstructedBy
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.RoomDatabaseConstructor
import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

/**
 * The local database (Room KMP/SQLite): sessions and their strokes. Version 7. The schema is exported to `storage/schemas/` on every build (under version control),
 * so that a migration can be tested against the previous schema. A schema change goes as follows: increase `version`, add a `Migration(n, n+1)`
 * to [Migrations.ALL] and rebuild (the new schema file is added). Earlier analyses (from before phase 4) exist only in memory and are not migrated.
 *
 * Creating a database: Android `AppDatabase.get(context)` (androidMain; framework SQLite, the existing database file `roei-coach.db`), iOS `openAppDatabase()`
 * (bundled SQLite in Application Support), tests `AppDatabase.inMemory(...)` (Android) or `inMemoryAppDatabase()` (jvm/iOS).
 */
@Database(entities = [SessionEntity::class, StrokeEntity::class, SeatEntity::class, ErgStrokeEntity::class], version = 7, exportSchema = true)
@ConstructedBy(AppDatabaseConstructor::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun sessions(): SessionDao

    companion object {
        const val NAME = "roei-coach.db"
    }
}

/** Room generates the `actual` per platform (KSP); needed because Room KMP does not create the database via reflection. */
@Suppress("KotlinNoActualForExpect")
expect object AppDatabaseConstructor : RoomDatabaseConstructor<AppDatabase> {
    override fun initialize(): AppDatabase
}

/** Migrations between schema versions. */
object Migrations {
    /** 1 -> 2 (v0.4.1): the coach can choose which strokes are in the mean; null = automatic. */
    val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(connection: SQLiteConnection) {
            connection.execSQL("ALTER TABLE `sessions` ADD COLUMN `selectionJson` TEXT")
        }
    }
    /** 2 -> 3 (v0.5.0): crew sessions: `sessions.boatType` and the table `seats` (a row per seat, its own raw file per seat except the stroke seat). */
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
    /** 3 -> 4 (v0.5.1): sweep rowing: the oar side per seat (`seats.oarSide`; existing seats are sculling: "none"). */
    val MIGRATION_3_4 = object : Migration(3, 4) {
        override fun migrate(connection: SQLiteConnection) {
            connection.execSQL("ALTER TABLE `seats` ADD COLUMN `oarSide` TEXT NOT NULL DEFAULT 'none'")
        }
    }
    /** 4 -> 5 (v0.6.0): the viewing angle per session (`sessions.viewMode`): existing sessions are side view ("zijaanzicht"); drone sessions (top view, "bovenaanzicht") are new. */
    val MIGRATION_4_5 = object : Migration(4, 5) {
        override fun migrate(connection: SQLiteConnection) {
            connection.execSQL("ALTER TABLE `sessions` ADD COLUMN `viewMode` TEXT NOT NULL DEFAULT 'zijaanzicht'")
        }
    }
    /**
     * 5 -> 6 (Ergometer mode, step D): the erg fields of the session (`sessions.erg*`; existing sessions have none: null, offset 0, version 0) and the table `erg_strokes`
     * (a row per ergometer stroke).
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
    /** 6 -> 7 (0.8.0): `sessions.analysisState`: "pending" = a Live/erg recording that has not been analysed yet; existing sessions are "done". */
    val MIGRATION_6_7 = object : Migration(6, 7) {
        override fun migrate(connection: SQLiteConnection) {
            connection.execSQL("ALTER TABLE `sessions` ADD COLUMN `analysisState` TEXT NOT NULL DEFAULT 'done'")
        }
    }
    val ALL: Array<Migration> = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
}
