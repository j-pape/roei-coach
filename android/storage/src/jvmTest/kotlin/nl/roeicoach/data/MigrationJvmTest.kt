package nl.roeicoach.data

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import kotlinx.coroutines.test.runTest
import okio.Path.Companion.toOkioPath
import org.junit.Rule
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Phase 9b-5: migrations 1..6 to 7 on a real SQLite (the bundled driver, as on iOS) with the exported schema files in `storage/schemas/`: Room builds the old database
 * from the schema file, we put a session in, the migrations run and Room checks the resulting schema against version 7 (tables, columns, indices, identity hash).
 * In addition the Android tests in `:app` (`MigrationTest`) run the same migrations on the device's framework SQLite (Robolectric), the path existing users take.
 */
class MigrationJvmTest {
    private val dbPath: Path = Files.createTempDirectory("roei-migration").resolve("migratie.db")

    @get:Rule val helper = MigrationTestHelper(
        Paths.get("schemas"), dbPath, BundledSQLiteDriver(), AppDatabase::class, { AppDatabaseConstructor.initialize() },
    )

    private fun insertSession(c: SQLiteConnection) = c.execSQL(
        "INSERT INTO sessions (createdAt, source, videoUri, videoName, name, videoWidth, videoHeight, videoRotation, durationSec, fps, roiX, roiY, roiW, roiH, startSec, " +
            "footMode, settingsJson, appVersion, analysisVersion, rawFile, strokeCount, reliableCount, hasGps, kpiMeanJson) " +
            "VALUES (1000, 'gallery', 'content://x', 'J06.mp4', 'Jos', 1920, 1080, 0, 26.7, 30.0, 0.1, 0.1, 0.5, 0.5, 0.0, 'none', '{}', '0.4.0', 2, 'a/raw.json.gz', 11, 6, 0, '{\"length\":2.2}')",
    )

    private fun text(c: SQLiteConnection, sql: String): String? = c.prepare(sql).use { st -> if (st.step() && !st.isNull(0)) st.getText(0) else null }

    @Test fun everyOlderSchemaMigratesToSevenWithoutLosingTheSession() {
        for (from in 1..6) {
            val old = helper.createDatabase(from)
            insertSession(old)
            old.close()
            val c = helper.runMigrationsAndValidate(7, Migrations.ALL.toList()) // validates tables, columns, indices and identity hash against 7.json
            try {
                assertEquals("Jos", text(c, "SELECT name FROM sessions WHERE id = 1"), "from version $from")
                assertEquals("11", text(c, "SELECT strokeCount FROM sessions WHERE id = 1"))
                assertEquals("{\"length\":2.2}", text(c, "SELECT kpiMeanJson FROM sessions WHERE id = 1"))
                assertEquals("done", text(c, "SELECT analysisState FROM sessions WHERE id = 1"), "existing sessions are analysed")
                assertEquals("zijaanzicht", text(c, "SELECT viewMode FROM sessions WHERE id = 1"))
                assertNull(text(c, "SELECT selectionJson FROM sessions WHERE id = 1"))
                assertEquals("0", text(c, "SELECT COUNT(*) FROM erg_strokes"))
                assertEquals("b6e0b8dc472c73ca7e9f7fa7b34b08e8", text(c, "SELECT identity_hash FROM room_master_table"))
            } finally { c.close() }
            Files.deleteIfExists(dbPath)
        }
    }

    @Test fun aMigratedDatabaseOpensInTheAppAndTheDaoReadsIt() = runTest {
        val old = helper.createDatabase(1)
        insertSession(old)
        old.close()
        val db = openAppDatabase(dbPath.toOkioPath()) // with Migrations.ALL, like the app
        try {
            val s = assertNotNull(db.sessions().session(1))
            assertEquals("Jos", s.name)
            assertEquals(11, s.strokeCount)
            assertEquals(ANALYSIS_DONE, s.analysisState)
            assertEquals(VIEW_SIDE, s.viewMode)
            assertTrue(db.sessions().seats(1).isEmpty())
            val id = db.sessions().saveSession(s.copy(id = 0, name = "nieuw"), emptyList())
            assertEquals(2, db.sessions().count())
            assertEquals("nieuw", db.sessions().session(id)?.name)
        } finally { db.close() }
    }
}
