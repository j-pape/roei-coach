package nl.roeicoach.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import nl.roeicoach.analysis.AnalysisResult
import nl.roeicoach.analysis.VideoAnalyzer
import nl.roeicoach.core.AnalysisMode
import nl.roeicoach.core.withEventDefinition
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import okio.Path.Companion.toOkioPath

/** Opslag van sessies: Room (in-memory) en het ruwe per-frame-bestand, met de golden-invoer van J06. Heropenen geeft hetzelfde resultaat zonder beeldverwerking. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SessionStoreTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var db: AppDatabase
    private lateinit var store: SessionStore
    private val settings = SessionSettings(VideoAnalyzer.PARAMS.strokes.method, AnalysisMode.Offline, "CPU", true)

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = AppDatabase.inMemory(ctx)
        store = SessionStore(ctx, db, File(tmp.root, "sessions"))
    }

    @After fun tearDown() = db.close()

    private fun analyse(clip: String = "J06"): AnalysisResult = AnalysisResult.compute("$clip.mp4", GoldenInput.raw(clip), VideoAnalyzer.PARAMS, AnalysisMode.Offline)

    @Test fun rawFileRoundTripGivesTheSameAnalysis() {
        val r = analyse()
        val f = File(tmp.root, "raw.json.gz")
        RawStore.write(okio.FileSystem.SYSTEM, f.toOkioPath(), RawBundle(r.raw, emptyList()))
        assertTrue(f.length() in 10_000..2_000_000)
        val back = RawStore.read(okio.FileSystem.SYSTEM, f.toOkioPath())
        assertEquals(r.raw.frames.size, back.raw.frames.size)
        assertEquals(r.video.width, back.raw.video.width)
        val r2 = AnalysisResult.compute("J06.mp4", back.raw, VideoAnalyzer.PARAMS, AnalysisMode.Offline)
        assertEquals(r.strokeList.size, r2.strokeList.size)
        r.strokeList.forEachIndexed { i, s ->
            assertEquals(s.catchTimeSec, r2.strokeList[i].catchTimeSec, 1e-3)
            assertEquals(s.finishTimeSec, r2.strokeList[i].finishTimeSec, 1e-3)
            assertEquals(r.assessed!!.profiles[i].quality!!.reliable, r2.assessed!!.profiles[i].quality!!.reliable)
        }
        assertTrue(r.strokeList.size >= 9)
    }

    @Test fun sessionIsSavedWithItsStrokesAndReopenedWithoutRecompute() = runBlocking {
        val r = analyse()
        val id = store.save(r, "content://media/1", SessionRecorder.SOURCE_GALLERY, settings)
        val e = store.session(id)!!
        assertEquals(r.strokeList.size, e.strokeCount)
        // één beoordeling (gecalibreerd venster) voor speler en overzicht; betrouwbaar in het overzicht = beoordeling betrouwbaar én geldige handvatbaan
        assertEquals(SessionAnalytics.derive(r, null).reliableCount, e.reliableCount)
        assertTrue(e.reliableCount <= r.assessed!!.profiles.count { it.quality?.reliable == true })
        assertEquals("J06.mp4", e.videoName)
        assertEquals("content://media/1", e.videoUri)
        assertEquals(SessionAnalytics.VERSION, e.analysisVersion)
        assertNotNull(e.kpiMeanJson)
        assertNotNull(e.odiagramJson)
        assertTrue(store.fileOfAsFile(e).exists())
        val strokes = store.strokes(id)
        assertEquals(r.strokeList.size, strokes.size)
        assertEquals(strokes.indices.toList(), strokes.map { it.idx })
        assertEquals(r.strokeList[3].catchTimeSec, strokes[3].catchSec, 1e-9)
        strokes.forEach { assertNotNull(it.orderStatement) }
        assertTrue(strokes.any { it.kpiJson != null })
        assertTrue(strokes.any { it.profileJson != null })
        val kpi = SessionJson.kpisFrom(e.kpiMeanJson)!!
        assertTrue(kpi["length"]!! > 0.5)
        assertEquals(101, SessionJson.odiagramFrom(e.odiagramJson)!!.drive.handle.size)
        val opened = store.open(id)!!
        assertEquals(r.strokeList.size, opened.result.strokeList.size)
        assertEquals(e.reliableCount, opened.derived.reliableCount)
        assertEquals(e.meanSpm!!, opened.derived.meanSpm!!, 1e-9)
    }

    @Test fun renameHeightAndDeleteRemoveFilesButNotTheVideo() = runBlocking {
        val id = store.save(analyse("J07"), "content://media/2", SessionRecorder.SOURCE_GALLERY, settings)
        store.rename(id, "  Jos  ")
        assertEquals("Jos", store.session(id)!!.name)
        store.rename(id, "   ")
        assertNull(store.session(id)!!.name)
        store.setRiderHeight(id, 178)
        assertEquals(178, store.session(id)!!.riderHeightCm)
        val opened = store.open(id)!!
        assertTrue(opened.derived.torsoFromHeight)
        assertEquals(0.29 * 1.78, opened.derived.torsoMeters, 1e-9)
        val raw = store.fileOfAsFile(store.session(id)!!)
        assertTrue(raw.exists())
        assertEquals(1, store.count())
        store.delete(id)
        assertEquals(0, store.count())
        assertNull(store.session(id))
        assertTrue(store.strokes(id).isEmpty()) // cascade
        assertFalse(raw.exists())
        assertFalse(raw.parentFile!!.exists())
    }

    @Test fun sessionsAreListedNewestFirst() = runBlocking {
        val a = store.save(analyse("J06"), "u1", SessionRecorder.SOURCE_GALLERY, settings)
        Thread.sleep(5)
        val b = store.save(analyse("J07"), "u2", SessionRecorder.SOURCE_LIVE, settings)
        assertEquals(listOf(b, a), store.list().map { it.id })
        assertEquals("live", store.session(b)!!.source)
    }

    @Test fun settingsRoundTrip() {
        val s = SessionSettings.fromJson(settings.toJson())
        assertEquals(settings.method, s.method)
        assertEquals(AnalysisMode.Offline, s.mode)
        assertTrue(s.hullTracking)
    }

    @Test fun derivedSummaryMatchesTheCore() {
        val r = analyse()
        val d = SessionAnalytics.derive(r, null)
        assertEquals(r.strokeList.size, d.strokes.size)
        assertEquals(SessionAnalytics.torsoMeters(null), d.torsoMeters, 0.0)
        assertFalse(d.torsoFromHeight)
        d.strokes.forEach { assertTrue(it.timing != null) }
        assertTrue(d.averageIndices.all { d.strokes[it].eligible && d.strokes[it].reliable && d.strokes[it].kpi!!.valid && d.strokes[it].od!!.result.valid })
        assertEquals(5, d.averageIndices.size)
        assertTrue(d.selection.auto)
        val withHeight = SessionAnalytics.kpiParams(178)
        assertEquals(0.10 / (0.29 * 1.78), withHeight.turnDistanceT, 1e-9)
    }

    @Test fun manualSelectionIsPersistedAndUsedForTheMean() = runBlocking {
        val r = analyse()
        val id = store.save(r, "u", SessionRecorder.SOURCE_GALLERY, settings)
        val auto = store.open(id)!!.derived
        assertTrue(auto.selection.auto)
        val elig = auto.selection.eligibleIndices
        assertTrue(elig.size >= 6) // J06: meer in aanmerking komende halen dan de 5 in het gemiddelde
        val manual = elig.take(3)
        store.setSelection(id, manual, SessionAnalytics.derive(r, null, manual))
        val e = store.session(id)!!
        assertEquals(manual, SessionJson.selectionFrom(e.selectionJson))
        val reopened = store.open(id)!!.derived
        assertEquals(manual, reopened.averageIndices)
        assertFalse(reopened.selection.auto)
        // het opgeslagen gemiddelde (voor het vergelijken met andere sessies) hoort bij de keuze
        assertTrue(SessionJson.kpisFrom(e.kpiMeanJson)!!["length"]!! > 0)
        store.setSelection(id, null, auto)
        assertTrue(store.open(id)!!.derived.selection.auto)
    }

    @Test fun pendingLiveSessionBecomesAnalysedWhenTheResultIsReplaced() = runBlocking {
        val live = analyse("J06")
        val id = store.save(live, "content://media/2", SessionRecorder.SOURCE_LIVE, settings, name = "Roeier", analysisState = ANALYSIS_PENDING)
        val before = store.session(id)!!
        assertTrue(before.needsAnalysis)
        assertEquals(ANALYSIS_PENDING, before.analysisState)
        // de zware analyse achteraf: een ander resultaat (hier J07) vervangt het live-resultaat, id en naam blijven
        val heavy = analyse("J07")
        assertTrue(store.replaceResult(id, heavy, settings))
        val after = store.session(id)!!
        assertFalse(after.needsAnalysis)
        assertEquals(ANALYSIS_DONE, after.analysisState)
        assertEquals("Roeier", after.name)
        assertEquals(SessionRecorder.SOURCE_LIVE, after.source)
        assertEquals(heavy.strokeList.size, after.strokeCount)
        assertEquals(heavy.strokeList.size, store.strokes(id).size)
        assertEquals(1, store.list().size)
        // heropenen geeft het nieuwe resultaat
        assertEquals(heavy.strokeList.size, store.open(id)!!.result.strokeList.size)
        assertFalse(store.replaceResult(id + 99, heavy, settings))
    }

    @Test fun startOfFallsBackToTheTapFrameWithoutTrackingFrames() {
        val raw = GoldenInput.raw("J06")
        // de golden-invoer heeft geen volgkaders per beeld: terugval op het tikkader en de starttijd van de opname
        val (roi, t) = SessionReanalysis.startOf(raw)
        assertEquals(raw.initialRoi.x, roi.x, 0.0)
        assertEquals(raw.startSec, t, 0.0)
    }

    @Test fun eventDefinitionIsStoredInSettingsAndOldSessionsAreHandExtrema() {
        val blade = SessionSettings(VideoAnalyzer.PARAMS.strokes.method, AnalysisMode.Live, "CPU", true, nl.roeicoach.core.EventDefinition.BLADE)
        assertEquals(nl.roeicoach.core.EventDefinition.BLADE, SessionSettings.fromJson(blade.toJson()).events)
        // instellingen van voor 0.8.0 kennen het veld niet: handextrema
        val old = """{"method":"hand","mode":"live","delegate":"CPU","hullTracking":true}"""
        assertEquals(nl.roeicoach.core.EventDefinition.HAND_EXTREMA, SessionSettings.fromJson(old).events)
        assertEquals(nl.roeicoach.core.EventDefinition.HAND_EXTREMA, SessionSettings(VideoAnalyzer.PARAMS.strokes.method, AnalysisMode.Live, "CPU", true).events)
    }

    @Test fun settingOffGivesTheSameResultAsBefore() {
        // uit = de standaardparameters: dezelfde halen als zonder de instelling
        val base = AnalysisResult.compute("J06.mp4", GoldenInput.raw("J06"), VideoAnalyzer.PARAMS, AnalysisMode.Live)
        val off = AnalysisResult.compute("J06.mp4", GoldenInput.raw("J06"), VideoAnalyzer.PARAMS.withEventDefinition(nl.roeicoach.core.EventDefinition.HAND_EXTREMA), AnalysisMode.Live)
        assertEquals(base.strokeList.size, off.strokeList.size)
        base.strokeList.forEachIndexed { i, s ->
            assertEquals(s.catchTimeSec, off.strokeList[i].catchTimeSec, 0.0)
            assertEquals(s.finishTimeSec, off.strokeList[i].finishTimeSec, 0.0)
        }
        assertEquals(nl.roeicoach.core.EventDefinition.HAND_EXTREMA, base.params.strokes.eventDefinition)
    }

    @Test fun bladeDefinitionIsUsedAndPersistedAndReopenedWithTheStoredValue() = runBlocking {
        val params = VideoAnalyzer.PARAMS.withEventDefinition(nl.roeicoach.core.EventDefinition.BLADE)
        val r = AnalysisResult.compute("J06.mp4", GoldenInput.raw("J06"), params, AnalysisMode.Live)
        assertEquals(nl.roeicoach.core.EventDefinition.BLADE, r.params.strokes.eventDefinition)
        val bladeSettings = SessionSettings(params.strokes.method, AnalysisMode.Live, "CPU", true, params.strokes.eventDefinition)
        val id = store.save(r, "content://media/7", SessionRecorder.SOURCE_GALLERY, bladeSettings)
        assertEquals(nl.roeicoach.core.EventDefinition.BLADE, SessionSettings.fromJson(store.session(id)!!.settingsJson).events)
        // heropenen gebruikt de bewaarde definitie, ook als de instelling nu anders staat
        assertEquals(nl.roeicoach.core.EventDefinition.BLADE, store.open(id)!!.result.params.strokes.eventDefinition)
        // een sessie zonder bewaarde definitie opent met de handextrema
        val hid = store.save(analyse("J06"), "content://media/8", SessionRecorder.SOURCE_GALLERY, settings)
        assertEquals(nl.roeicoach.core.EventDefinition.HAND_EXTREMA, store.open(hid)!!.result.params.strokes.eventDefinition)
    }
}
