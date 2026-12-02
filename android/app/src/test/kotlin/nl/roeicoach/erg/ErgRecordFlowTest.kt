package nl.roeicoach.erg

import nl.roeicoach.erg.ErgRecordFlow.Action
import nl.roeicoach.erg.ErgRecordFlow.Phase
import nl.roeicoach.erg.ErgRecordFlow.StopReason
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ErgRecordFlowTest {
    @Test
    fun startWachtOpDeEersteHaalEnStopptNaStilte() {
        val f = ErgRecordFlow(idleStopSec = 15.0)
        assertEquals(Phase.IDLE, f.phase)
        assertTrue(f.startNow(1000) is Action.StartRecording)
        assertEquals(Phase.WAITING, f.phase)
        assertNull(f.tick(5000))
        f.onStroke(7000)
        assertEquals(Phase.ACTIVE, f.phase)
        assertEquals(7000L, f.firstStrokeMs)
        f.onStroke(9000)
        assertNull(f.tick(23_000)) // 14 s na de laatste haal
        val a = f.tick(24_100) as Action.StopRecording // 15,1 s
        assertEquals(StopReason.IDLE, a.reason)
        assertEquals(Phase.STOPPING, f.phase)
        assertNull(f.tick(60_000)) // maar één stop
        f.reset()
        assertEquals(Phase.IDLE, f.phase)
    }

    @Test
    fun deTellerTelt_alsEersteTellerZonderVoorgangerOfBijVerandering() {
        // PM5-stijl: meldt alleen bij een haal; nog geen teller bekend -> de eerste telt als haal
        val pm = ErgRecordFlow()
        pm.startNow(0)
        pm.onStrokeCount(1000, null) // bericht zonder teller
        assertEquals(Phase.WAITING, pm.phase)
        pm.onStrokeCount(2000, 41)
        assertEquals(Phase.ACTIVE, pm.phase)
        // FTMS-stijl: teller elke seconde, alleen een verandering is een haal; de beginstand (voor Start bekend) telt niet
        val ft = ErgRecordFlow()
        ft.onStrokeCount(0, 10); ft.onStrokeCount(1000, 10)
        ft.startNow(1500)
        ft.onStrokeCount(2000, 10); ft.onStrokeCount(3000, 10)
        assertEquals(Phase.WAITING, ft.phase)
        ft.onStrokeCount(4000, 11)
        assertEquals(Phase.ACTIVE, ft.phase)
        assertEquals(4000L, ft.firstStrokeMs)
    }

    @Test
    fun einddeWorkoutVanDePm5StopptAlleenEenLopendeOpname() {
        val f = ErgRecordFlow()
        assertNull(f.onWorkoutState(0, 10)) // niet bezig
        f.startNow(0)
        assertNull(f.onWorkoutState(500, 10)) // nog geen haal: niet stoppen
        f.onStroke(1000)
        assertNull(f.onWorkoutState(2000, 1)) // workout bezig
        val a = f.onWorkoutState(3000, 10) as Action.StopRecording
        assertEquals(StopReason.WORKOUT_END, a.reason)
        val g = ErgRecordFlow(); g.startNow(0); g.onStroke(1)
        assertTrue(g.onWorkoutState(2, 12) is Action.StopRecording)
        val h = ErgRecordFlow(); h.startNow(0); h.onStroke(1)
        assertNull(h.onWorkoutState(2, null))
    }

    @Test
    fun handmatigStoppenKanAltijd() {
        val f = ErgRecordFlow()
        assertNull(f.manualStop(0)) // niets te stoppen
        f.startNow(0)
        assertEquals(StopReason.MANUAL, (f.manualStop(100) as Action.StopRecording).reason)
        val g = ErgRecordFlow(); g.startNow(0); g.onStroke(10)
        assertEquals(StopReason.MANUAL, (g.manualStop(1000) as Action.StopRecording).reason)
    }

    @Test
    fun aftellenStartDeOpnameNaTienSecondenEnKanAfgebrokenWorden() {
        val f = ErgRecordFlow(countdownSec = 10.0)
        f.startCountdown(0)
        assertEquals(Phase.COUNTDOWN, f.phase)
        assertEquals(10, f.countdownLeft(0))
        assertEquals(4, f.countdownLeft(6000))
        assertNull(f.tick(9_900))
        assertTrue(f.tick(10_000) is Action.StartRecording)
        assertEquals(Phase.WAITING, f.phase)
        // afbreken tijdens het aftellen
        val g = ErgRecordFlow(); g.startCountdown(0)
        assertNull(g.manualStop(3000))
        assertEquals(Phase.IDLE, g.phase)
        assertNull(g.tick(20_000))
        // een haal tijdens het aftellen start niets
        val h = ErgRecordFlow(); h.startCountdown(0); h.onStroke(2000)
        assertEquals(Phase.COUNTDOWN, h.phase)
    }

    @Test
    fun zonderEnigeHaalStoptDeOpnameNaDeWachttijd() {
        val f = ErgRecordFlow(waitTimeoutSec = 60.0)
        f.startNow(0)
        assertNull(f.tick(59_000))
        assertEquals(StopReason.NO_STROKES, (f.tick(60_000) as Action.StopRecording).reason)
    }

    @Test
    fun instelbareStiltetijd() {
        val f = ErgRecordFlow(idleStopSec = 5.0)
        f.startNow(0); f.onStroke(0)
        assertNull(f.tick(4900))
        assertTrue(f.tick(5000) is Action.StopRecording)
    }
}
