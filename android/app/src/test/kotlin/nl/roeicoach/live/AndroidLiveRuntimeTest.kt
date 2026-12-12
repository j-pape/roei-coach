package nl.roeicoach.live

import nl.roeicoach.analysis.ArgbImage
import nl.roeicoach.analysis.DetectMode
import nl.roeicoach.analysis.PoseDetector
import nl.roeicoach.analysis.PoseDetectorFactory
import nl.roeicoach.analysis.PoseModel
import nl.roeicoach.core.EventDefinition
import nl.roeicoach.core.LM
import nl.roeicoach.core.Landmark
import nl.roeicoach.core.Pose
import nl.roeicoach.video.YuvFrame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The Android side of the live engine after the move to common code (phase 9c-4): the threads get the same names, priorities and daemon flags as before, the engine
 * runs its pose and snapshot thread on them, and stopping joins them. (The pipeline itself is tested in :core with a fake camera; here only what Android adds.)
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AndroidLiveRuntimeTest {
    @Test
    fun threadsKeepTheirNamesPrioritiesAndDaemonFlags() {
        val seen = CopyOnWriteArrayList<Triple<String, Int, Boolean>>()
        val done = CountDownLatch(3)
        for ((name, kind, daemon) in listOf(Triple("live-pose", LiveThreadKind.Pose, true), Triple("live-snapshot", LiveThreadKind.Snapshot, true), Triple("live-sidecar", LiveThreadKind.Worker, false))) {
            AndroidLiveRuntime.startThread(name, kind, daemon) {
                val t = Thread.currentThread()
                seen.add(Triple(t.name, t.priority, t.isDaemon))
                done.countDown()
            }
        }
        assertTrue(done.await(5, TimeUnit.SECONDS))
        val byName = seen.associateBy { it.first }
        assertEquals(Thread.NORM_PRIORITY + 1, byName.getValue("live-pose").second)
        assertEquals(Thread.MIN_PRIORITY + 1, byName.getValue("live-snapshot").second)
        assertTrue(byName.getValue("live-pose").third && byName.getValue("live-snapshot").third)
        // the sidecar saving thread is not a daemon: the saving finishes even if the app is closing
        assertFalse(byName.getValue("live-sidecar").third)
        assertEquals(Thread.NORM_PRIORITY, byName.getValue("live-sidecar").second)
    }

    @Test
    fun interruptEndsSleepAndSignalWaits() {
        val sleepResult = AtomicBoolean(true)
        val acquireResult = AtomicBoolean(true)
        val signal = AndroidLiveRuntime.newSignal()
        val started = CountDownLatch(2)
        val sleeper = AndroidLiveRuntime.startThread("t-sleep", LiveThreadKind.Worker) { started.countDown(); sleepResult.set(AndroidLiveRuntime.sleep(60_000)) }
        val waiter = AndroidLiveRuntime.startThread("t-wait", LiveThreadKind.Worker) { started.countDown(); acquireResult.set(signal.acquire()) }
        assertTrue(started.await(5, TimeUnit.SECONDS))
        sleeper.interrupt(); waiter.interrupt()
        sleeper.join(5000); waiter.join(5000)
        assertFalse(sleepResult.get())
        assertFalse(acquireResult.get())
        // a permit that is there is taken
        signal.release()
        assertTrue(signal.acquire())
    }

    @Test
    fun locksAreReentrant() {
        val lock = AndroidLiveRuntime.newLock()
        assertEquals(3, lock.withLock { lock.withLock { 3 } })
    }

    @Test
    fun theEngineRunsOnTheRealThreadsAndStopsCleanly() {
        val threadNames = CopyOnWriteArrayList<String>()
        val factory = PoseDetectorFactory { _: PoseModel, _: DetectMode, _: Int, _: Boolean ->
            object : PoseDetector {
                override val delegateUsed = "CPU"
                override fun detect(image: ArgbImage, timestampMs: Long): List<Pose> {
                    threadNames.add(Thread.currentThread().name)
                    return listOf(List(33) { i -> if (i == LM.leftShoulder || i == LM.rightShoulder) Landmark(0.5, 0.4, 0.0, 1.0) else Landmark(0.5, 0.6, 0.0, 1.0) })
                }
                override fun close() {}
            }
        }
        val views = CopyOnWriteArrayList<LiveView>()
        val engine = LiveEngine(AndroidLiveRuntime, factory, { EventDefinition.HAND_EXTREMA }, { views.add(it) }, {})
        val y = ByteArray(640 * 360) { 100 }
        val c = ByteArray(640 * 360 / 4) { 128.toByte() }
        val frame = YuvFrame(640, 360, 0, 0, y, 640, 1, c, 320, 1, c, 320, 1, bt709 = true, fullRange = true)
        engine.start()
        engine.selectRower(0.5, 0.5)
        var offered = 0
        val until = System.currentTimeMillis() + 10_000
        while (views.size < 5 && System.currentTimeMillis() < until) {
            val pf = engine.pool.obtain()
            if (pf != null) { pf.fillFrom(frame, 0); pf.timeSec = offered / 15.0; offered++; engine.offer(pf) }
            Thread.sleep(20)
        }
        assertTrue("no views: offered $offered", views.size >= 5)
        assertTrue(views.all { it.hasPerson })
        assertEquals(setOf("live-pose"), threadNames.toSet())
        engine.stop()
        val n = views.size
        Thread.sleep(300)
        assertEquals("the pose thread must be gone after stop", n, views.size)
        assertNotNull(engine.videoInfo)
    }
}
