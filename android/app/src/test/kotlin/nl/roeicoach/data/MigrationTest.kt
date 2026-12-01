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
    private val dir = File("schemas/nl.roeicoach.data.AppDatabase")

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
            assertEquals(5, db.openHelper.readableDatabase.version)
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
            assertEquals(5, db.openHelper.readableDatabase.version)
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
            assertEquals(5, db.openHelper.readableDatabase.version)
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

    @Test fun schemaFilesExistForBothVersions() {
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
    }
}
