package nl.roeicoach.data

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Migratie 1 -> 2 (v0.4.1) en 2 -> 3 (v0.5.0, ploegsessies): bouwt een versie-1-database op uit het geëxporteerde schema (`schemas/.../1.json`), zet er een sessie in, opent hem met Room en de
 * migraties en controleert dat de rij behouden blijft, de nieuwe kolom leeg is en Room het resulterende schema accepteert (identiteitshash van versie 2).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MigrationTest {
    private val dir = File("../storage/schemas/nl.roeicoach.data.AppDatabase") // de schema-export van Room staat sinds fase 9b-5 in :storage

    private fun createV1(ctx: Context, name: String) = createFromSchema(ctx, name, 1)

    /** Bouwt een database op uit het geëxporteerde schema van `version`, met één sessie (en bij versie 3 een skullende plaats); `extra` mag nog rijen toevoegen. */
    private fun createFromSchema(ctx: Context, name: String, version: Int, extra: (SupportSQLiteDatabase) -> Unit = {}) {
        val schema = JSONObject(File(dir, "$version.json").readText()).getJSONObject("database")
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(ctx).name(name).callback(object : SupportSQLiteOpenHelper.Callback(version) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    val ents = schema.getJSONArray("entities")
                    for (i in 0 until ents.length()) {
                        val e = ents.getJSONObject(i)
                        val table = e.getString("tableName")
                        db.execSQL(e.getString("createSql").replace("\${TABLE_NAME}", table))
                        val ix = e.optJSONArray("indices")
                        if (ix != null) for (j in 0 until ix.length()) db.execSQL(ix.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table))
                    }
                    val q = schema.getJSONArray("setupQueries")
                    for (i in 0 until q.length()) db.execSQL(q.getString(i))
                    db.execSQL(
                        "INSERT INTO sessions (createdAt, source, videoUri, videoName, name, videoWidth, videoHeight, videoRotation, durationSec, fps, roiX, roiY, roiW, roiH, startSec, " +
                            "footMode, settingsJson, appVersion, analysisVersion, rawFile, strokeCount, reliableCount, hasGps, kpiMeanJson) " +
                            "VALUES (1000, 'gallery', 'content://x', 'J06.mp4', 'Jos', 1920, 1080, 0, 26.7, 30.0, 0.1, 0.1, 0.5, 0.5, 0.0, 'none', '{}', '0.4.0', 2, 'a/raw.json.gz', 11, 6, 0, '{\"length\":2.2}')",
                    )
                    extra(db)
                }
                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
            }).build(),
        )
        helper.writableDatabase.close()
        helper.close()
    }

    @Test fun migrationAddsSelectionColumnAndKeepsTheSession() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        ctx.deleteDatabase("migtest.db")
        createV1(ctx, "migtest.db")
        val db = Room.databaseBuilder(ctx, AppDatabase::class.java, "migtest.db").addMigrations(*Migrations.ALL).allowMainThreadQueries().build()
        try {
            val s = db.sessions().session(1)
            assertNotNull(s)
            assertEquals("Jos", s!!.name)
            assertEquals("{\"length\":2.2}", s.kpiMeanJson)
            assertEquals(11, s.strokeCount)
            assertNull(s.selectionJson)
            db.sessions().setSelection(1, "[3,4,6]", s.kpiMeanJson, null, null)
            assertEquals(listOf(3, 4, 6), SessionJson.selectionFrom(db.sessions().session(1)!!.selectionJson))
            assertEquals(7, db.openHelper.readableDatabase.version)
            // 2 -> 3: de sessie is geen ploegsessie en de tabel `seats` bestaat (insert en lezen, cascade bij verwijderen)
            assertNull(s.boatType)
            assertTrue(db.sessions().seats(1).isEmpty())
            db.sessions().insertSeats(listOf(SeatEntity(sessionId = 1, seat = 1, label = "boeg", rawFile = "a/seat1.json.gz", direction = 1, vetoed = 0, missing = 5, detectedFraction = 0.99)))
            assertEquals("boeg", db.sessions().seats(1).single().label)
            db.sessions().delete(1)
            assertTrue(db.sessions().seats(1).isEmpty())
        } finally {
            db.close()
            ctx.deleteDatabase("migtest.db")
        }
    }

    /** 3 -> 4 (v0.5.1): bestaande plaatsen van een ploegsessie blijven staan en zijn skullen ("none"); nieuwe plaatsen kunnen een riemkant bewaren. */
    @Test fun migrationThreeToFourAddsOarSideAndKeepsTheSeats() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        ctx.deleteDatabase("mig34.db")
        createFromSchema(ctx, "mig34.db", 3) { db ->
            db.execSQL("UPDATE sessions SET boatType = '4x' WHERE id = 1")
            db.execSQL("INSERT INTO seats (sessionId, seat, label, rawFile, direction, vetoed, missing, detectedFraction) VALUES (1, 0, '1 (slag)', '', -1, 0, 3, 0.8)")
            db.execSQL("INSERT INTO seats (sessionId, seat, label, rawFile, direction, vetoed, missing, detectedFraction) VALUES (1, 1, '2', 'a/seat1.json.gz', -1, 2, 5, 0.7)")
        }
        val db = Room.databaseBuilder(ctx, AppDatabase::class.java, "mig34.db").addMigrations(*Migrations.ALL).allowMainThreadQueries().build()
        try {
            assertEquals(7, db.openHelper.readableDatabase.version)
            val s = db.sessions().session(1)!!
            assertEquals("4x", s.boatType)
            val seats = db.sessions().seats(1)
            assertEquals(2, seats.size)
            assertEquals(listOf("none", "none"), seats.map { it.oarSide })
            assertEquals("a/seat1.json.gz", seats[1].rawFile)
            assertEquals(0.7, seats[1].detectedFraction, 1e-9)
            // een nieuwe plaats bewaart de kant van de riem
            db.sessions().insertSeats(listOf(SeatEntity(sessionId = 1, seat = 2, label = "3", rawFile = "a/seat2.json.gz", direction = -1, vetoed = 0, missing = 0, detectedFraction = 1.0, oarSide = "starboard")))
            assertEquals("starboard", db.sessions().seats(1).last().oarSide)
        } finally {
            db.close()
            ctx.deleteDatabase("mig34.db")
        }
    }

    /** 4 -> 5 (v0.6.0): bestaande sessies (ook ploegsessies) blijven staan en zijn zijaanzicht; een drone-sessie bewaart "bovenaanzicht". */
    @Test fun migrationFourToFiveAddsViewModeAndKeepsTheSessions() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        ctx.deleteDatabase("mig45.db")
        createFromSchema(ctx, "mig45.db", 4) { db ->
            db.execSQL("UPDATE sessions SET boatType = '8+' WHERE id = 1")
            db.execSQL("INSERT INTO seats (sessionId, seat, label, rawFile, direction, vetoed, missing, detectedFraction, oarSide) VALUES (1, 0, 'slag', '', 1, 0, 3, 0.9, 'port')")
        }
        val db = Room.databaseBuilder(ctx, AppDatabase::class.java, "mig45.db").addMigrations(*Migrations.ALL).allowMainThreadQueries().build()
        try {
            assertEquals(7, db.openHelper.readableDatabase.version)
            val s = db.sessions().session(1)!!
            assertEquals("zijaanzicht", s.viewMode)
            assertEquals("8+", s.boatType)
            assertEquals("Jos", s.name)
            assertEquals("port", db.sessions().seats(1).single().oarSide)
            // een nieuwe drone-sessie: bovenaanzicht
            val id = db.sessions().saveSession(s.copy(id = 0, viewMode = VIEW_TOP, boatType = null, name = "drone"), emptyList())
            assertEquals("bovenaanzicht", db.sessions().session(id)!!.viewMode)
            assertEquals("zijaanzicht", db.sessions().session(1)!!.viewMode)
        } finally {
            db.close()
            ctx.deleteDatabase("mig45.db")
        }
    }

    /** 5 -> 6 (Ergometer-stand): bestaande sessies blijven ongewijzigd (geen erg-gegevens); een sessie kan erg-rijen bewaren en ze verdwijnen met de sessie (cascade). */
    @Test fun migrationFiveToSixAddsErgFieldsAndKeepsTheSessions() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        ctx.deleteDatabase("mig56.db")
        createFromSchema(ctx, "mig56.db", 5) { db ->
            db.execSQL("UPDATE sessions SET boatType = '4x', viewMode = 'zijaanzicht' WHERE id = 1")
        }
        val db = Room.databaseBuilder(ctx, AppDatabase::class.java, "mig56.db").addMigrations(*Migrations.ALL).allowMainThreadQueries().build()
        try {
            assertEquals(7, db.openHelper.readableDatabase.version)
            val s = db.sessions().session(1)!!
            assertEquals("Jos", s.name)
            assertEquals("4x", s.boatType)
            assertEquals(11, s.strokeCount)
            // geen erg-gegevens bij een bestaande sessie
            assertNull(s.ergKind); assertNull(s.ergName); assertNull(s.ergFirmware); assertNull(s.ergSyncMode); assertNull(s.ergSyncJson); assertNull(s.ergFile)
            assertEquals(0.0, s.ergManualMs, 0.0)
            assertEquals(0, s.ergAnalysisVersion)
            assertTrue(db.sessions().ergStrokes(1).isEmpty())
            // erg-rijen bewaren, de schuif wijzigen en lezen
            db.sessions().replaceErg(1, listOf(ergRow(0, 10.5), ergRow(1, 13.0)), "EXACT", "{\"mode\":\"EXACT\"}", 1, "PM5", "PM5 4300", "459.037", "a/erg-raw.jsonl.gz")
            db.sessions().setErgManual(1, -250.0)
            val s2 = db.sessions().session(1)!!
            assertEquals("PM5", s2.ergKind); assertEquals("EXACT", s2.ergSyncMode); assertEquals(-250.0, s2.ergManualMs, 0.0); assertEquals("a/erg-raw.jsonl.gz", s2.ergFile)
            assertEquals(listOf(10.5, 13.0), db.sessions().ergStrokes(1).map { it.videoStartSec })
            // opnieuw vervangen laat geen oude rijen achter
            db.sessions().replaceErg(1, listOf(ergRow(0, 11.0)), "EXACT", "{}", 2, "PM5", "x", null, "a/erg-raw.jsonl.gz")
            assertEquals(1, db.sessions().ergStrokes(1).size)
            // cascade: de rijen verdwijnen met de sessie
            db.sessions().delete(1)
            assertTrue(db.sessions().ergStrokes(1).isEmpty())
        } finally {
            db.close()
            ctx.deleteDatabase("mig56.db")
        }
    }

    private fun ergRow(i: Int, videoStart: Double) = ErgStrokeEntity(
        sessionId = 1, idx = i, strokeCount = i + 1, phoneNanos = 1_000L * i, pmTimeSec = 10.0 + i, driveTimeSec = 0.85, recoveryTimeSec = 1.3, driveLengthM = 1.4, strokeDistanceM = 9.0, peakForceN = 780.0,
        avgForceN = 400.0, workJ = 410.0, powerW = 190, splitSec500 = 120.0, spm = 28.0, heartRate = null, dragFactor = 115, anomalies = "", videoStartSec = videoStart, videoStrokeIdx = i, curveJson = null,
    )

    @Test fun migration6to7MarksExistingSessionsAsAnalysed() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        ctx.deleteDatabase("mig67.db")
        createFromSchema(ctx, "mig67.db", 6)
        val db = Room.databaseBuilder(ctx, AppDatabase::class.java, "mig67.db").addMigrations(*Migrations.ALL).allowMainThreadQueries().build()
        try {
            assertEquals(7, db.openHelper.readableDatabase.version)
            val s = db.sessions().session(1)!!
            assertEquals(ANALYSIS_DONE, s.analysisState)
            assertEquals(false, s.needsAnalysis)
            assertEquals(11, s.strokeCount)
        } finally { db.close(); ctx.deleteDatabase("mig67.db") }
    }

    /**
     * Fase 9b-5 (Room KMP): schema 7 en zijn identity-hash zijn gelijk gebleven aan die van de uitgebrachte versie (0.8.x). Wie dit wijzigt, wijzigt de database van bestaande gebruikers:
     * dan hoort er een nieuwe schemaversie met migratie bij, geen aangepaste hash.
     */
    @Test fun schemaSevenIdentityHashIsUnchanged() {
        val v7 = JSONObject(File(dir, "7.json").readText()).getJSONObject("database")
        assertEquals(7, v7.getInt("version"))
        assertEquals("b6e0b8dc472c73ca7e9f7fa7b34b08e8", v7.getString("identityHash"))
        assertEquals(listOf("sessions", "strokes", "seats", "erg_strokes"), (0 until v7.getJSONArray("entities").length()).map { v7.getJSONArray("entities").getJSONObject(it).getString("tableName") })
    }

    @Test fun schemaFilesExistForBothVersions() {
        assertTrue(File(dir, "7.json").exists())
        assertTrue(File(dir, "7.json").readText().contains("analysisState"))
        assertTrue(Migrations.ALL.any { it.startVersion == 6 && it.endVersion == 7 })
        assertTrue(File(dir, "1.json").exists())
        assertTrue(File(dir, "2.json").exists())
        assertTrue(File(dir, "2.json").readText().contains("selectionJson"))
        assertTrue(File(dir, "3.json").exists())
        assertTrue(File(dir, "3.json").readText().contains("boatType"))
        assertTrue(Migrations.ALL.any { it.startVersion == 1 && it.endVersion == 2 })
        assertTrue(Migrations.ALL.any { it.startVersion == 2 && it.endVersion == 3 })
        assertTrue(File(dir, "4.json").exists())
        assertTrue(File(dir, "4.json").readText().contains("oarSide"))
        assertTrue(Migrations.ALL.any { it.startVersion == 3 && it.endVersion == 4 })
        assertTrue(File(dir, "5.json").exists())
        assertTrue(File(dir, "5.json").readText().contains("viewMode"))
        assertTrue(Migrations.ALL.any { it.startVersion == 4 && it.endVersion == 5 })
        assertTrue(File(dir, "6.json").exists())
        assertTrue(File(dir, "6.json").readText().contains("erg_strokes"))
        assertTrue(Migrations.ALL.any { it.startVersion == 5 && it.endVersion == 6 })
    }
}
