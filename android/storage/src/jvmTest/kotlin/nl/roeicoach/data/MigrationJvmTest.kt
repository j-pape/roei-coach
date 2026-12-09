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
 * Fase 9b-5: de migraties 1..6 naar 7 op een echte SQLite (de gebundelde driver, zoals op iOS) met de geëxporteerde schemabestanden in `storage/schemas/`: Room bouwt de oude database
 * op uit het schemabestand, wij zetten er een sessie in, de migraties draaien en Room controleert het resulterende schema tegen versie 7 (tabellen, kolommen, indices, identity-hash).
 * Daarnaast draaien de Android-tests in `:app` (`MigrationTest`) dezelfde migraties op de framework-SQLite van het toestel (Robolectric), het pad dat de bestaande gebruikers gebruiken.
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
            val c = helper.runMigrationsAndValidate(7, Migrations.ALL.toList()) // valideert tabellen, kolommen, indices en identity-hash tegen 7.json
            try {
                assertEquals("Jos", text(c, "SELECT name FROM sessions WHERE id = 1"), "vanaf versie $from")
                assertEquals("11", text(c, "SELECT strokeCount FROM sessions WHERE id = 1"))
                assertEquals("{\"length\":2.2}", text(c, "SELECT kpiMeanJson FROM sessions WHERE id = 1"))
                assertEquals("done", text(c, "SELECT analysisState FROM sessions WHERE id = 1"), "bestaande sessies zijn geanalyseerd")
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
        val db = openAppDatabase(dbPath.toOkioPath()) // met Migrations.ALL, zoals de app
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
