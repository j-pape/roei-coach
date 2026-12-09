package nl.roeicoach.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import nl.roeicoach.analysis.AnalysisResult
import nl.roeicoach.analysis.VideoAnalyzer
import nl.roeicoach.core.AnalysisMode
import nl.roeicoach.core.erg.ErgDeviceKind
import nl.roeicoach.core.erg.ErgSyncMode
import nl.roeicoach.core.erg.ForceAxis
import nl.roeicoach.core.erg.ForceCurve
import nl.roeicoach.core.erg.ForceCurveFormat
import nl.roeicoach.core.erg.ForceUnit
import nl.roeicoach.core.erg.ForceUnitDecision
import nl.roeicoach.core.erg.SyncQuality
import nl.roeicoach.erg.DemoErgLog
import nl.roeicoach.erg.ErgJson
import nl.roeicoach.erg.ErgSyncInfo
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

/**
 * Ergometerdata bij een sessie (stap D), end-to-end op de golden-clip J06: een demo-erg-log waarvan de halen op de video-inpikken liggen (bekende verschuiving 250 ms) wordt aan de sessie
 * gekoppeld; de synchronisatie moet die verschuiving terugvinden. Opslaan, heropenen, herberekenen uit het log en verwijderen (met de bestanden).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ErgStoreTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var db: AppDatabase
    private lateinit var store: SessionStore
    private lateinit var sidecars: File
    private val settings = SessionSettings(VideoAnalyzer.PARAMS.strokes.method, AnalysisMode.Offline, "CPU", true)

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = AppDatabase.inMemory(ctx)
        sidecars = File(tmp.root, "sidecars").also { it.mkdirs() }
        store = SessionStore(ctx, db, File(tmp.root, "sessions"), sidecars)
    }

    @After fun tearDown() = db.close()

    private fun analyse(): AnalysisResult = AnalysisResult.compute("Roei-coach-20261202-120000.mp4", GoldenInput.raw("J06"), VideoAnalyzer.PARAMS, AnalysisMode.Offline)

    /** Slaat J06 als live-sessie op (met zijspoor-bestandjes in de app-map) en koppelt een demo-erg-log met de gegeven soort en verschuiving. */
    private suspend fun savedWithErg(kind: ErgDeviceKind, offset: Double = 0.25): Long {
        val id = store.save(analyse(), "content://media/1", SessionRecorder.SOURCE_LIVE, settings)
        val log = DemoErgLog.write(File(tmp.root, "in/erg.jsonl.gz"), kind, store.strokes(id).map { it.catchSec }, offset)
        store.attachErg(id, log, DemoErgLog.SYNTHETIC_CLOCK, kind, if (kind == ErgDeviceKind.DEMO_PM5) "Demo PM5" else "Demo WaterRower", "demo-fw")
        return id
    }

    @Test fun pm5LogWordtGekoppeldEnDeSyncVindtDeVerschuivingTerug() = runBlocking {
        val id = savedWithErg(ErgDeviceKind.DEMO_PM5, 0.25)
        val e = store.session(id)!!
        assertEquals("DEMO_PM5", e.ergKind); assertEquals("Demo PM5", e.ergName); assertEquals("demo-fw", e.ergFirmware); assertEquals("EXACT", e.ergSyncMode)
        assertEquals(nl.roeicoach.erg.ErgAnalysis.VERSION, e.ergAnalysisVersion)
        // het log staat in de sessiemap (en het ingaande bestand is verplaatst)
        val f = store.ergFileOfAsFile(e)!!
        assertTrue(f.exists()); assertEquals("erg-raw.jsonl.gz", f.name); assertEquals(store.fileOfAsFile(e).parentFile, f.parentFile)
        assertFalse(File(tmp.root, "in/erg.jsonl.gz").exists())
        val o = store.open(id)!!
        val erg = o.result.erg!!
        assertEquals(id, erg.sessionId)
        assertEquals(ErgSyncMode.EXACT, erg.sync.mode)
        assertEquals(SyncQuality.GOOD, erg.sync.quality)
        // de bekende verschuiving van 250 ms (de video-inpik komt 0,25 s na het begin van de curve), binnen 30 ms
        assertEquals(250.0, erg.sync.offsetSec * 1000, 30.0)
        assertTrue("gekoppeld ${erg.sync.matched} van ${store.strokes(id).size}", erg.sync.matched >= store.strokes(id).size - 1)
        assertTrue(erg.sync.spreadMs!! < 40.0)
        assertTrue(erg.rows.size >= 9)
        assertTrue(erg.hasCurves)
        val s = erg.rows.first { it.stroke.forceCurve != null }.stroke
        assertEquals(ForceAxis.TIME, s.forceCurve!!.xKind); assertEquals(36, s.forceCurve!!.size); assertNotNull(s.peakForceN); assertNotNull(s.powerW)
        // het begin van elke gekoppelde erg-haal (met de gevonden verschuiving en drift) ligt binnen 40 ms van zijn video-inpik
        val catches = store.strokes(id).map { it.catchSec }
        for (r in erg.rows) { val vi = r.videoIndex ?: continue; assertEquals(catches[vi], r.videoStartSec!!, 0.04) }
        assertEquals(0.0, erg.manualOffsetMs, 0.0)
        // de handmatige schuif wordt bewaard en teruggelezen
        store.setErgManual(id, -120.0)
        assertEquals(-120.0, store.open(id)!!.result.erg!!.manualOffsetMs, 0.0)
        // een sessie zonder erg heeft geen erg-gegevens
        val plain = store.save(analyse(), "content://media/2", SessionRecorder.SOURCE_GALLERY, settings)
        assertNull(store.open(plain)!!.result.erg)
    }

    @Test fun ftmsLogGeeftPerHaalSyncZonderCurves() = runBlocking {
        val id = savedWithErg(ErgDeviceKind.DEMO_WATERROWER, 0.25)
        val erg = store.open(id)!!.result.erg!!
        assertEquals(ErgSyncMode.PER_STROKE, erg.sync.mode)
        assertTrue(erg.sync.quality == SyncQuality.GOOD || erg.sync.quality == SyncQuality.FAIR)
        assertTrue(erg.sync.matched >= 8)
        assertNotNull(erg.sync.precisionSec); assertTrue(erg.sync.precisionSec!! in 1.0..2.0)
        assertFalse(erg.hasCurves)
        assertTrue(erg.rows.all { it.stroke.powerW != null && it.videoStartSec != null })
        // de erg-haal valt (met de gevonden verschuiving) bij een video-haal
        val catches = store.strokes(id).map { it.catchSec }
        for (r in erg.rows) { val vi = r.videoIndex ?: continue; assertEquals(catches[vi], r.videoStartSec!!, 1.0) }
    }

    @Test fun herberekenenUitHetLogGeeftDezelfdeUitkomstEnDraaitBijEenOudeVersie() = runBlocking {
        val id = savedWithErg(ErgDeviceKind.DEMO_PM5, 0.25)
        val first = store.open(id)!!.result.erg!!
        val offset = first.sync.offsetSec
        // de rijen verloren (bv. beschadigd): herberekenen uit het ruwe log zet ze terug
        db.sessions().deleteErgStrokes(id)
        assertTrue(db.sessions().ergStrokes(id).isEmpty())
        assertTrue(store.recomputeErg(id))
        val again = store.open(id)!!.result.erg!!
        assertEquals(first.rows.size, again.rows.size)
        assertEquals(offset, again.sync.offsetSec, 1e-9)
        // een oudere versie van de erg-analyse: bij het openen automatisch opnieuw berekend
        val e = store.session(id)!!
        db.sessions().setErg(id, e.ergKind, e.ergName, e.ergFirmware, e.ergSyncMode, e.ergSyncJson, e.ergFile, 0)
        db.sessions().deleteErgStrokes(id)
        val reopened = store.open(id)!!
        assertEquals(nl.roeicoach.erg.ErgAnalysis.VERSION, reopened.entity.ergAnalysisVersion)
        assertEquals(first.rows.size, reopened.result.erg!!.rows.size)
        // de handmatige schuif blijft bij herberekenen
        store.setErgManual(id, 300.0)
        store.recomputeErg(id)
        assertEquals(300.0, store.open(id)!!.result.erg!!.manualOffsetMs, 0.0)
        // zonder log kan er niet herberekend worden en gaat er niets stuk
        store.ergFileOfAsFile(store.session(id)!!)!!.delete()
        assertFalse(store.recomputeErg(id))
    }

    @Test fun verwijderenHaaltOokHetErgLogHetZijsporEnDeSessiemapWeg() = runBlocking {
        val id = savedWithErg(ErgDeviceKind.DEMO_PM5)
        val e = store.session(id)!!
        val name = e.videoName.removeSuffix(".mp4")
        val sideFile = File(sidecars, "$name.roei.json").also { it.writeText("{}") }
        val sideErg = File(sidecars, "$name.erg-raw.jsonl.gz").also { it.writeText("x") }
        val other = File(sidecars, "Roei-coach-andere.roei.json").also { it.writeText("{}") }
        val dirOf = store.fileOfAsFile(e).parentFile!!
        assertTrue(dirOf.exists())
        store.delete(id)
        assertNull(store.session(id))
        assertFalse(dirOf.exists()); assertFalse(sideFile.exists()); assertFalse(sideErg.exists())
        assertTrue(db.sessions().ergStrokes(id).isEmpty())
        assertTrue("andere zijsporen blijven staan", other.exists())
    }

    @Test fun alleenWissenHaaltAllesWegMaarGalerijSessiesLatenDeZijsporenStaan() = runBlocking {
        val a = savedWithErg(ErgDeviceKind.DEMO_PM5)
        val b = savedWithErg(ErgDeviceKind.DEMO_WATERROWER)
        val gallery = store.save(analyse(), "content://media/9", SessionRecorder.SOURCE_GALLERY, settings)
        val gName = store.session(gallery)!!.videoName.removeSuffix(".mp4")
        val live = store.session(a)!!.videoName.removeSuffix(".mp4")
        File(sidecars, "$live.roei.json").writeText("{}")
        val dirs = listOf(a, b, gallery).map { store.fileOfAsFile(store.session(it)!!).parentFile!! }
        store.deleteAll()
        assertEquals(0, store.count())
        assertTrue(dirs.none { it.exists() })
        assertFalse(File(sidecars, "$live.roei.json").exists())
        // (de galerij-sessie had dezelfde videonaam als de live-sessie in deze test: het zijspoor hoort bij de live-sessie)
        assertEquals(live, gName)
    }

    /** Slaat J06 op en koppelt een demo-PM5-log met de gegeven aantallen late-piek- en dubbele-piekhalen (zoals `DemoErgLog`). */
    private suspend fun savedPm5(lateModulo: Int, doubleEvery: Int): Long {
        val id = store.save(analyse(), "content://media/1", SessionRecorder.SOURCE_LIVE, settings)
        val log = DemoErgLog.write(File(tmp.root, "in/erg2.jsonl.gz"), ErgDeviceKind.DEMO_PM5, store.strokes(id).map { it.catchSec }, 0.25, lateModulo = lateModulo, doubleEvery = doubleEvery)
        store.attachErg(id, log, DemoErgLog.SYNTHETIC_CLOCK, ErgDeviceKind.DEMO_PM5, "Demo PM5", "demo-fw")
        return id
    }

    @Test fun gecombineerdeAnalyseVindtDeLatePiekEnDeDubbelePiekUitHetDemoLog() = runBlocking {
        val id = savedPm5(lateModulo = 3, doubleEvery = 3) // late piek bij k % 3 == 1 (4 van 10), dubbele piek bij k % 3 == 0 (3 van 10)
        val o = store.open(id)!!
        val comb = o.result.erg!!.combined!!
        val types = comb.findings.map { it.type }
        assertTrue("late piek niet gevonden: $types", nl.roeicoach.core.erg.ErgFindingType.LATE_PEAK in types)
        assertTrue("dubbele piek niet gevonden: $types", nl.roeicoach.core.erg.ErgFindingType.DOUBLE_PEAK in types)
        val late = comb.findings.first { it.type == nl.roeicoach.core.erg.ErgFindingType.LATE_PEAK }
        assertEquals(4, late.ergStrokes.size)
        assertTrue(late.args["medianPeakPct"]!! in 55.0..70.0)
        // momenten liggen binnen de video (voor stilstaande beelden) en de teksten bestaan
        for (f in comb.findings) for (t in f.videoMoments) assertTrue("moment $t buiten de video", t > 0 && t < o.entity.durationSec + 1)
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        for (f in comb.findings) assertTrue(nl.roeicoach.erg.ErgFindingTexts.text(ctx, f).length > 20)
        assertNotNull(comb.meanCurve); assertEquals(10, comb.meanCurve!!.count)
        // zonder late en dubbele pieken in het log: die bevindingen verschijnen niet
        val id2 = savedPm5(lateModulo = 0, doubleEvery = 0)
        val t2 = store.open(id2)!!.result.erg!!.combined!!.findings.map { it.type }
        assertFalse(nl.roeicoach.core.erg.ErgFindingType.LATE_PEAK in t2); assertFalse(nl.roeicoach.core.erg.ErgFindingType.DOUBLE_PEAK in t2)
    }

    @Test fun gecombineerdeAnalyseBijFtmsGeeftGeenCurveEnGeenCrash() = runBlocking {
        val id = savedWithErg(ErgDeviceKind.DEMO_WATERROWER, 0.25)
        val comb = store.open(id)!!.result.erg!!.combined!!
        assertEquals(ErgSyncMode.PER_STROKE, comb.mode)
        assertNull(comb.meanCurve)
        assertTrue(comb.shapes.isEmpty())
        assertTrue("minder dan 15 gekoppelde halen: geen correlaties", comb.correlations.isEmpty())
        assertNotNull(comb.power)
        assertTrue(comb.findings.none { it.type == nl.roeicoach.core.erg.ErgFindingType.POWER_POSTURE_LINK })
    }

    @Test fun jsonCodecBewaartCurveEnSynchronisatie() {
        val c = ForceCurve(listOf(10.04, 400.55, 780.0), ForceAxis.DISTANCE, 0.0296, ForceCurveFormat.NEW_0043_UNCERTAIN, ForceUnitDecision(ForceUnit.DECI_LBF, false, 0.97))
        val b = ErgJson.curveFromJson(ErgJson.curveToJson(c))
        assertEquals(ForceAxis.DISTANCE, b.xKind); assertEquals(0.0296, b.spacing!!, 1e-9); assertEquals(ForceUnit.DECI_LBF, b.unit.unit); assertFalse(b.unit.confident)
        assertEquals(listOf(10.0, 400.6, 780.0), b.forcesN) // op 0,1 N afgerond
        val info = ErgSyncInfo(ErgSyncMode.PER_STROKE, SyncQuality.FAIR, -0.84, 0.0, 0.0, 17, 310.0, 1.3, 2, true, 4.2, 50.0, "REALTIME")
        val back = ErgJson.syncFromJson(ErgJson.syncToJson(info, nl.roeicoach.live.SidecarClock(5L, "REALTIME", 6L, 7L)))
        assertEquals(SyncQuality.FAIR, back.quality); assertEquals(-0.84, back.offsetSec, 1e-9); assertEquals(2, back.shift); assertTrue(back.priorOnly); assertEquals(1.3, back.precisionSec!!, 1e-9)
        assertEquals(7L, ErgJson.clockFromJson(ErgJson.syncToJson(info, nl.roeicoach.live.SidecarClock(5L, "REALTIME", 6L, 7L)))!!.refNanoTimeNs)
        assertNull(ErgJson.clockFromJson(ErgJson.syncToJson(info, null)))
    }
}
