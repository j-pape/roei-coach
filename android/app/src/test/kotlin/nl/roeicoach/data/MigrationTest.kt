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
 * Migratie 1 -> 2 (v0.4.1): bouwt een versie-1-database op uit het geëxporteerde schema (`schemas/.../1.json`), zet er een sessie in, opent hem met Room en de
 * migraties en controleert dat de rij behouden blijft, de nieuwe kolom leeg is en Room het resulterende schema accepteert (identiteitshash van versie 2).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MigrationTest {
    private val dir = File("schemas/nl.roeicoach.data.AppDatabase")

    private fun createV1(ctx: Context, name: String) {
        val schema = JSONObject(File(dir, "1.json").readText()).getJSONObject("database")
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(ctx).name(name).callback(object : SupportSQLiteOpenHelper.Callback(1) {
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
            assertEquals(2, db.openHelper.readableDatabase.version)
        } finally {
            db.close()
            ctx.deleteDatabase("migtest.db")
        }
    }

    @Test fun schemaFilesExistForBothVersions() {
        assertTrue(File(dir, "1.json").exists())
        assertTrue(File(dir, "2.json").exists())
        assertTrue(File(dir, "2.json").readText().contains("selectionJson"))
        assertTrue(Migrations.ALL.any { it.startVersion == 1 && it.endVersion == 2 })
    }
}
