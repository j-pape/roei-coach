package nl.roeicoach.drone

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import nl.roeicoach.data.AppDatabase
import nl.roeicoach.data.SessionStore
import nl.roeicoach.data.VIEW_SIDE
import nl.roeicoach.data.VIEW_TOP
import nl.roeicoach.core.drone.BoatPose
import nl.roeicoach.core.drone.DroneAnalyzer
import nl.roeicoach.core.drone.DroneConfig
import nl.roeicoach.core.drone.DroneCycles
import nl.roeicoach.core.drone.OarSide
import nl.roeicoach.core.drone.OarTrack
import nl.roeicoach.core.drone.PrecheckLevel
import nl.roeicoach.core.drone.Rig
import nl.roeicoach.core.drone.RigModel
import nl.roeicoach.video.VideoInfo
import nl.roeicoach.video.YuvFrame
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
import kotlin.math.cos
import nl.roeicoach.data.inMemory
import nl.roeicoach.data.fileOfAsFile
import nl.roeicoach.data.saveDrone
import nl.roeicoach.data.openDrone

/** Drone mode in the app: grayscale image from the decoded frame (rotation, downscaling), storing and reopening of the measurements and the session with top-view viewing angle. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DroneAppTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var db: AppDatabase
    private lateinit var store: SessionStore

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = AppDatabase.inMemory(ctx)
        store = SessionStore(ctx, db, File(tmp.root, "sessions"))
    }

    @After fun tearDown() = db.close()

    private fun yuv(w: Int, h: Int, luma: (x: Int, y: Int) -> Int, rowStride: Int = w, pixelStride: Int = 1, cropLeft: Int = 0, cropTop: Int = 0): YuvFrame {
        val y = ByteArray((h + cropTop) * rowStride + 16)
        for (yy in 0 until h) for (xx in 0 until w) y[(cropTop + yy) * rowStride + (cropLeft + xx) * pixelStride] = luma(xx, yy).toByte()
        val c = ByteArray(8)
        return YuvFrame(w, h, cropLeft, cropTop, y, rowStride, pixelStride, c, 1, 1, c, 1, 1, true, false)
    }

    @Test fun grayCopiesLumaRowByRowRespectingStridesAndCrop() {
        val f = yuv(6, 4, { x, y -> 10 * y + x }, rowStride = 9, pixelStride = 1, cropLeft = 2, cropTop = 1)
        val g = DroneRunner.toGray(f, 0, 1)
        assertEquals(6, g.w); assertEquals(4, g.h)
        for (y in 0 until 4) for (x in 0 until 6) assertEquals(10 * y + x, g.at(y * 6 + x))
    }

    @Test fun grayAppliesRotationLikeTheDisplayedImage() {
        // source 6 x 4; displayed after 90 degrees: 4 wide, 6 high, displayed (dx, dy) = source (dy, H-1-dx)
        val f = yuv(6, 4, { x, y -> 10 * y + x })
        val g = DroneRunner.toGray(f, 90, 1)
        assertEquals(4, g.w); assertEquals(6, g.h)
        for (dy in 0 until 6) for (dx in 0 until 4) assertEquals(10 * (3 - dx) + dy, g.at(dy * 4 + dx))
        val g180 = DroneRunner.toGray(f, 180, 1)
        assertEquals(10 * 3 + 5, g180.at(0)); assertEquals(0, g180.at(g180.w * g180.h - 1))
        val g270 = DroneRunner.toGray(f, 270, 1)
        assertEquals(4, g270.w)
        for (dy in 0 until 6) for (dx in 0 until 4) assertEquals(10 * dx + (5 - dy), g270.at(dy * 4 + dx))
    }

    @Test fun grayDownscalesByBlockAverage() {
        val f = yuv(8, 4, { x, y -> if ((x / 2 + y / 2) % 2 == 0) 100 else 200 })
        val g = DroneRunner.toGray(f, 0, 2)
        assertEquals(4, g.w); assertEquals(2, g.h)
        // every 2x2 block is uniform: average = the value
        assertEquals(100, g.at(0)); assertEquals(200, g.at(1)); assertEquals(200, g.at(4)); assertEquals(100, g.at(5))
        val f2 = yuv(4, 2, { x, _ -> if (x % 2 == 0) 0 else 100 })
        assertEquals(50, DroneRunner.toGray(f2, 0, 2).at(0))
    }

    /** A synthetic outcome: 24 spm, whole degrees, both oars equal, hull constant. */
    private fun outcome(fps: Double = 30.0, secs: Int = 30): DroneOutcome {
        val n = (fps * secs).toInt()
        val times = DoubleArray(n) { it / fps }
        fun angle(shift: Double) = DoubleArray(n) { i -> Math.round(-60 + 95 * (0.5 - 0.5 * cos(2 * Math.PI * (times[i] - shift) * 24 / 60))).toDouble() }
        val rig = RigModel(30.0, 1, Rig.SCULL, 5.0, 30.0, 26.0, 26.0, OarSide.STARBOARD)
        fun track(side: OarSide, a: DoubleArray) = OarTrack(0, side, 26.0 * side.sign, 5.0, a, DoubleArray(n) { 6.5 }, DoubleArray(n) { 12.3 }, DroneCycles.detectStrokes(times, a))
        val oars = listOf(track(OarSide.PORT, angle(0.0)), track(OarSide.STARBOARD, angle(0.02)))
        val poses = List(n) { BoatPose(400.0 + it * 0.01, 300.0, -Math.PI / 2, 240.0, 6.0, 1.0, 60.0) }
        val valid = BooleanArray(n) { true }
        val res = DroneAnalyzer(DroneConfig.PRESETS["1x"]!!).summarize(fps, times, rig, 240.0, poses, valid, oars, emptyList(), 1.0) { 1.0 }
        return DroneOutcome(res, VideoInfo(848, 478, 0, secs.toDouble(), "video/avc", fps), "c06.mp4", 3.0, "1x", 0.5, 0.6, 848, 478, 12_345)
    }

    @Test fun syntheticOutcomeIsAcceptedAndMeasuresTheStrokeRate() {
        val o = outcome()
        assertEquals(PrecheckLevel.OK, o.result.precheck.level)
        assertEquals(24.0, o.result.spm!!, 0.3)
        assertEquals(-60.0, o.result.seats[0].catchDeg!!.mean, 1.0)
    }

    @Test fun droneFileRoundTripGivesTheSameSummary() {
        val o = outcome()
        val f = File(tmp.root, "drone.json.gz")
        DroneStore.write(f, o)
        assertTrue(f.length() in 1_000..2_000_000)
        val b = DroneStore.read(f)
        assertEquals(o.fileName, b.fileName)
        assertEquals(o.startSec, b.startSec, 1e-9)
        assertEquals(o.rasterW, b.rasterW)
        assertEquals(o.result.times.size, b.result.times.size)
        assertEquals(o.result.precheck.level, b.result.precheck.level)
        assertEquals(o.result.spm!!, b.result.spm!!, 1e-6)
        assertEquals(o.result.seats[0].strokes, b.result.seats[0].strokes)
        assertEquals(o.result.seats[0].catchDeg!!.mean, b.result.seats[0].catchDeg!!.mean, 1e-6)
        assertEquals(o.result.seats[0].finishDeg!!.mean, b.result.seats[0].finishDeg!!.mean, 1e-6)
        assertEquals(o.result.seats[0].arcDeg!!.mean, b.result.seats[0].arcDeg!!.mean, 1e-6)
        assertEquals(o.result.oars[1].angleDeg[100], b.result.oars[1].angleDeg[100], 0.0)
        assertEquals(o.result.rig.sigma, b.result.rig.sigma, 1e-9)
    }

    @Test fun droneSessionIsStoredAsTopViewAndReopenedWithoutTheVideo() = runBlocking {
        val o = outcome()
        val id = store.saveDrone(o, "file:///x/c06.mp4", null)
        val e = store.session(id)!!
        assertEquals(VIEW_TOP, e.viewMode)
        assertNull(e.boatType)
        assertEquals(o.result.seats[0].strokes, e.strokeCount)
        assertEquals(o.result.spm!!, e.meanSpm!!, 1e-9)
        assertTrue(e.rawFile.endsWith("drone.json.gz"))
        assertTrue(store.fileOfAsFile(e).exists())
        val (e2, back) = store.openDrone(id)!!
        assertEquals(e.id, e2.id)
        assertEquals(PrecheckLevel.OK, back.result.precheck.level)
        // a regular session is not a drone session
        assertNull(store.openDrone(9999))
        store.delete(id)
        assertNull(store.session(id))
        assertTrue(!store.fileOfAsFile(e).exists())
    }

    @Test fun uncertainDroneSessionKeepsNoNumbers() = runBlocking {
        val good = outcome()
        // second oar shifted 40 degrees: port/starboard deviate -> uncertain
        val bad = good.result.oars.let { o -> listOf(o[0], OarTrack(0, OarSide.STARBOARD, o[1].pivotU, o[1].pivotV, DoubleArray(o[1].angleDeg.size) { o[1].angleDeg[it] + 40 }, o[1].score, o[1].blade, o[1].strokes)) }
        val res = DroneAnalyzer(DroneConfig.PRESETS["1x"]!!).summarize(
            good.result.fps, good.result.times, good.result.rig, good.result.refLengthPx, good.result.poses, good.result.valid, bad, emptyList(), 1.0,
        ) { 1.0 }
        assertEquals(PrecheckLevel.ONZEKER, res.precheck.level)
        assertTrue(res.precheck.reasons.isNotEmpty())
        val id = store.saveDrone(DroneOutcome(res, good.video, good.fileName, good.startSec, good.preset, good.tapU, good.tapV, good.rasterW, good.rasterH, 1), "file:///x/c09.mp4", null)
        val e = store.session(id)!!
        assertEquals(0, e.strokeCount)
        assertNull(e.meanSpm)
        assertEquals(VIEW_TOP, e.viewMode)
        assertNotNull(e.settingsJson)
        assertEquals(VIEW_SIDE, nl.roeicoach.data.SessionEntityDefaults.viewMode)
    }
}
