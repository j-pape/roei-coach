package nl.roeicoach.erg

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import nl.roeicoach.core.erg.ErgDeviceKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.time.Duration

/** Ergometer mode without camera: connect the demo, the log gets the name of the recording, is closed, and a new temporary log follows. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ErgViewModelFlowTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private fun advance(sec: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(sec))

    @Test
    fun demoConnectsAndTheLogFollowsTheNameOfTheRecording() {
        val vm = ErgViewModel(app)
        vm.sessionMode = true
        vm.choice = ErgChoice.DEMO_PM5
        vm.rowerName = "Test Roeier"
        vm.connect(null)
        advance(8)
        assertTrue(vm.state.value.toString(), vm.state.value is ErgConnState.Connected)
        assertTrue(vm.live.value.rawPackets > 20)
        assertNotNull(vm.capabilities.value)
        assertTrue(vm.capabilities.value!!.forceCurve)
        assertNotNull(vm.live.value.paceSec500)
        val pending = File(vm.logFile.value!!)
        assertTrue(pending.name.startsWith("pending-erg-"))
        assertEquals("sidecars", pending.parentFile!!.name)

        // recording starts: the log gets the name of the recording, next to the sidecar
        val dir = pending.parentFile!!
        vm.recordHooks.onStarted("Roei-coach-20261202-120000", dir)
        val named = File(dir, "Roei-coach-20261202-120000.erg-raw.jsonl.gz")
        assertEquals(named.path, vm.logFile.value)
        assertTrue(named.exists())
        assertFalse(pending.exists())
        advance(6)

        // recording done (without session): the log is closed and readable
        vm.recordHooks.onFinished("Roei-coach-20261202-120000", true, null)
        val log = ErgLog.read(named)
        assertTrue(log.complete)
        assertEquals("Demo PM5", log.header["device"])
        assertEquals("DEMO_PM5", log.header["kind"])
        assertTrue(log.packets.size > 50)
        assertTrue(log.packets.any { it.characteristic == 0x14 }) // firmware from before the recording is in it too
        assertTrue(log.notes.any { it.second.startsWith("opname gestart: Roei-coach-20261202-120000 (rower: Test Roeier)") })
        assertTrue(log.notes.any { it.second.startsWith("opname gestopt") })
        assertTrue(log.infos.any { it.second == "recording" && it.third == "Roei-coach-20261202-120000" })
        assertEquals(named.path, vm.lastRecordingLog.value)
        // all packets are in ascending phone time
        assertTrue(log.packets.zipWithNext().all { (a, b) -> b.phoneNanos >= a.phoneNanos })

        // a new temporary log for the next recording, and it disappears if nothing happens with it
        val next = File(vm.logFile.value!!)
        assertTrue(next.name.startsWith("pending-erg-"))
        advance(2)
        vm.disconnect()
        advance(1)
        assertFalse(next.exists())
        assertTrue(named.exists()) // the recording log stays
        assertEquals(ErgConnState.Idle, vm.state.value)
    }

    @Test
    fun failedRecordingLeavesNoLogBehind() {
        val vm = ErgViewModel(app)
        vm.sessionMode = true
        vm.choice = ErgChoice.DEMO_WATERROWER
        vm.connect(null)
        advance(4)
        val dir = File(vm.logFile.value!!).parentFile!!
        vm.recordHooks.onStarted("Roei-coach-x", dir)
        vm.recordHooks.onFinished("Roei-coach-x", false, null)
        assertFalse(File(dir, "Roei-coach-x.erg-raw.jsonl.gz").exists())
        assertNull(vm.lastRecordingLog.value)
        vm.disconnect()
        advance(1)
        assertEquals(ErgDeviceKind.DEMO_WATERROWER, vm.source?.kind ?: ErgDeviceKind.DEMO_WATERROWER)
    }

    @Test
    fun gapWithAnomalyIsPutInTheLog() {
        val vm = ErgViewModel(app)
        vm.sessionMode = true
        vm.choice = ErgChoice.DEMO_PM5
        vm.connect(null)
        advance(5)
        val dir = File(vm.logFile.value!!).parentFile!!
        vm.recordHooks.onStarted("Roei-coach-gap", dir)
        (vm.source as DemoErgSource).simulateConnectionLoss(android.os.SystemClock.elapsedRealtimeNanos(), 3_000_000_000L)
        advance(8)
        assertTrue(vm.live.value.gaps >= 1)
        vm.recordHooks.onFinished("Roei-coach-gap", true, null)
        val log = ErgLog.read(File(dir, "Roei-coach-gap.erg-raw.jsonl.gz"))
        assertTrue(log.notes.any { it.second.startsWith("gat vanaf") })
        assertTrue(log.notes.any { it.second.contains("Reconnecting") })
        vm.disconnect()
        advance(1)
    }

    @Test
    fun handsFreeStartWaitsForTheFirstStrokeAndStopsAfterSilence() {
        val vm = ErgViewModel(app)
        vm.sessionMode = true
        vm.choice = ErgChoice.DEMO_PM5
        vm.connect(null)
        advance(3)
        assertEquals(ErgRecordFlow.Phase.IDLE, vm.phase.value)
        vm.startHandsFree()
        assertEquals(ErgRecordFlow.Phase.WAITING, vm.phase.value)
        assertTrue(vm.actions.tryReceive().getOrNull() is ErgRecordFlow.Action.StartRecording)
        // the demo PM5 reports a stroke within a few seconds (0x0036 with the stroke counter): the recording runs
        advance(5)
        assertEquals(ErgRecordFlow.Phase.ACTIVE, vm.phase.value)
        assertTrue(vm.flow.firstStrokeMs != null)
        advance(8)
        vm.tickFlow()
        assertEquals(ErgRecordFlow.Phase.ACTIVE, vm.phase.value) // the demo keeps rowing
        // the connection drops for 25 s: no more strokes, after 15 s the recording stops by itself
        (vm.source as DemoErgSource).simulateConnectionLoss(android.os.SystemClock.elapsedRealtimeNanos(), 25_000_000_000L)
        advance(10); vm.tickFlow()
        assertEquals(ErgRecordFlow.Phase.ACTIVE, vm.phase.value)
        advance(8); vm.tickFlow()
        assertEquals(ErgRecordFlow.Phase.STOPPING, vm.phase.value)
        val stop = vm.actions.tryReceive().getOrNull() as ErgRecordFlow.Action.StopRecording
        assertEquals(ErgRecordFlow.StopReason.IDLE, stop.reason)
        // the camera reports: saved. Summary and back to IDLE
        vm.recordHooks.onStarted("Roei-coach-hf", File(vm.logFile.value!!).parentFile!!)
        vm.recordHooks.onFinished("Roei-coach-hf", true, null)
        val sum = vm.summary.value!!
        assertTrue(sum.strokes >= 5)
        assertEquals(ErgRecordFlow.StopReason.IDLE, sum.reason)
        assertTrue(sum.avgPowerW!! in 150..260)
        assertEquals(ErgRecordFlow.Phase.IDLE, vm.phase.value)
        vm.disconnect(); advance(1)
    }

    @Test
    fun countdownStartsTheRecordingAndTheRecordButtonToggles() {
        val vm = ErgViewModel(app)
        vm.sessionMode = true
        vm.choice = ErgChoice.DEMO_WATERROWER
        vm.connect(null)
        advance(2)
        vm.startCountdown()
        assertEquals(ErgRecordFlow.Phase.COUNTDOWN, vm.phase.value)
        advance(5); vm.tickFlow()
        assertEquals(ErgRecordFlow.Phase.COUNTDOWN, vm.phase.value)
        advance(6); vm.tickFlow()
        assertTrue(vm.actions.tryReceive().getOrNull() is ErgRecordFlow.Action.StartRecording)
        assertTrue(vm.phase.value == ErgRecordFlow.Phase.WAITING || vm.phase.value == ErgRecordFlow.Phase.ACTIVE)
        vm.onRecordButton() // record button = stop
        assertEquals(ErgRecordFlow.Phase.STOPPING, vm.phase.value)
        assertTrue(vm.actions.tryReceive().getOrNull() is ErgRecordFlow.Action.StopRecording)
        vm.disconnect(); advance(1)
    }
}
