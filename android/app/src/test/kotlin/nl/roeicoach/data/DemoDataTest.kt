package nl.roeicoach.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import nl.roeicoach.demo.DemoData
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * The fake data for the iOS screenshots (`DemoData`, in :shared) runs here on the JVM with the regular calculation core and storage: four sessions, each reopenable; the erg session has
 * erg data and the crew session has a crew. This shows that the screenshots on iOS display real content and are not empty.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DemoDataTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var db: AppDatabase
    private lateinit var store: SessionStore

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = AppDatabase.inMemory(ctx)
        store = SessionStore(ctx, db, File(tmp.root, "sessions"), File(tmp.root, "sidecars"))
    }

    @After fun tearDown() = db.close()

    @Test fun seedsFourReopenableSessions() = runBlocking {
        val ids = DemoData.seed(store)
        assertEquals(4, ids.size)
        assertEquals(listOf("Demo 20 spm", "Demo 24 spm", "Demo ergometer", "Demo ploeg 2x"), ids.map { store.session(it)!!.name })
        for (id in ids.take(3)) {
            val o = store.open(id)!!
            assertTrue("session $id has strokes", o.result.strokeList.size >= 5)
            assertTrue(o.derived.strokes.isNotEmpty())
        }
        // seeding again wipes first: no duplicate sessions
        assertEquals(4, DemoData.seed(store).size)
        assertEquals(4, store.count())
    }

    @Test fun ergSessionHasErgDataAndCrewSessionACrew() = runBlocking {
        val ids = DemoData.seed(store)
        val erg = store.open(ids[2])!!.result.erg
        assertNotNull("erg data", erg)
        assertTrue(erg!!.rows.isNotEmpty())
        assertNull(store.open(ids[0])!!.result.erg)
        val crew = store.openCrew(ids[3])!!
        assertEquals(2, crew.crew.seats.size)
        assertEquals("2x", crew.entity.boatType)
    }
}
