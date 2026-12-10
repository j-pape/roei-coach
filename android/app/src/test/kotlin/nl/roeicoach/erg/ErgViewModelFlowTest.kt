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

/** De Ergometer-stand zonder camera: demo verbinden, de log krijgt de naam van de opname, wordt afgesloten, en een nieuwe tijdelijke log volgt. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ErgViewModelFlowTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private fun advance(sec: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(sec))

    @Test
    fun demoVerbindtEnDeLogVolgtDeNaamVanDeOpname() {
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

        // opname start: de log krijgt de naam van de opname, naast het zijspoor
        val dir = pending.parentFile!!
        vm.recordHooks.onStarted("Roei-coach-20261202-120000", dir)
        val named = File(dir, "Roei-coach-20261202-120000.erg-raw.jsonl.gz")
        assertEquals(named.path, vm.logFile.value)
        assertTrue(named.exists())
        assertFalse(pending.exists())
        advance(6)

        // opname klaar (zonder sessie): de log is afgesloten en leesbaar
        vm.recordHooks.onFinished("Roei-coach-20261202-120000", true, null)
        val log = ErgLog.read(named)
        assertTrue(log.complete)
        assertEquals("Demo PM5", log.header["device"])
        assertEquals("DEMO_PM5", log.header["kind"])
        assertTrue(log.packets.size > 50)
        assertTrue(log.packets.any { it.characteristic == 0x14 }) // firmware van vóór de opname zit er ook in
        assertTrue(log.notes.any { it.second.startsWith("opname gestart: Roei-coach-20261202-120000 (rower: Test Roeier)") })
        assertTrue(log.notes.any { it.second.startsWith("opname gestopt") })
        assertTrue(log.infos.any { it.second == "recording" && it.third == "Roei-coach-20261202-120000" })
        assertEquals(named.path, vm.lastRecordingLog.value)
        // alle pakketten staan op oplopende telefoontijd
        assertTrue(log.packets.zipWithNext().all { (a, b) -> b.phoneNanos >= a.phoneNanos })

        // een nieuwe tijdelijke log voor de volgende opname, en die verdwijnt als er niets mee gebeurt
        val next = File(vm.logFile.value!!)
        assertTrue(next.name.startsWith("pending-erg-"))
        advance(2)
        vm.disconnect()
        advance(1)
        assertFalse(next.exists())
        assertTrue(named.exists()) // de opnamelog blijft
        assertEquals(ErgConnState.Idle, vm.state.value)
    }

    @Test
    fun mislukteOpnameLaatGeenLogAchter() {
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
    fun gatMetAfwijkingWordtInDeLogGezet() {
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
    fun handsFreeStartWachtOpDeEersteHaalEnStoptNaStilte() {
        val vm = ErgViewModel(app)
        vm.sessionMode = true
        vm.choice = ErgChoice.DEMO_PM5
        vm.connect(null)
        advance(3)
        assertEquals(ErgRecordFlow.Phase.IDLE, vm.phase.value)
        vm.startHandsFree()
        assertEquals(ErgRecordFlow.Phase.WAITING, vm.phase.value)
        assertTrue(vm.actions.tryReceive().getOrNull() is ErgRecordFlow.Action.StartRecording)
        // de demo-PM5 meldt binnen enkele seconden een haal (0x0036 met de haalteller): de opname loopt
        advance(5)
        assertEquals(ErgRecordFlow.Phase.ACTIVE, vm.phase.value)
        assertTrue(vm.flow.firstStrokeMs != null)
        advance(8)
        vm.tickFlow()
        assertEquals(ErgRecordFlow.Phase.ACTIVE, vm.phase.value) // de demo roeit door
        // de verbinding valt 25 s weg: geen halen meer, na 15 s stopt de opname vanzelf
        (vm.source as DemoErgSource).simulateConnectionLoss(android.os.SystemClock.elapsedRealtimeNanos(), 25_000_000_000L)
        advance(10); vm.tickFlow()
        assertEquals(ErgRecordFlow.Phase.ACTIVE, vm.phase.value)
        advance(8); vm.tickFlow()
        assertEquals(ErgRecordFlow.Phase.STOPPING, vm.phase.value)
        val stop = vm.actions.tryReceive().getOrNull() as ErgRecordFlow.Action.StopRecording
        assertEquals(ErgRecordFlow.StopReason.IDLE, stop.reason)
        // de camera meldt: bewaard. Samenvatting en terug naar IDLE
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
    fun aftellenStartDeOpnameEnDeOpnameknopSchakelt() {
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
        vm.onRecordButton() // opnameknop = stoppen
        assertEquals(ErgRecordFlow.Phase.STOPPING, vm.phase.value)
        assertTrue(vm.actions.tryReceive().getOrNull() is ErgRecordFlow.Action.StopRecording)
        vm.disconnect(); advance(1)
    }
}
