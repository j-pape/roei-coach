package nl.roeicoach.erg

import nl.roeicoach.erg.ErgRecordFlow.Phase
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ErgSignalsTest {
    private fun ErgSignalLogic.step(t: Long, chosen: Boolean, phase: Phase, conn: Boolean = true) = update(t, chosen, phase, conn)

    @Test
    fun theSignalsFollowTheStateMachine() {
        val l = ErgSignalLogic()
        assertEquals(emptyList<ErgSignal>(), l.step(0, false, Phase.IDLE))
        assertEquals(listOf(ErgSignal.ROWER_FOUND), l.step(1000, true, Phase.IDLE)) // rower found
        assertEquals(emptyList<ErgSignal>(), l.step(1250, true, Phase.IDLE)) // no repeat
        l.step(2000, true, Phase.WAITING) // start: no signal (the video runs, waiting for the first stroke)
        assertEquals(listOf(ErgSignal.RECORDING_ACTIVE), l.step(9000, true, Phase.ACTIVE)) // first stroke: double beep
        assertEquals(emptyList<ErgSignal>(), l.step(9250, true, Phase.ACTIVE))
        assertEquals(listOf(ErgSignal.RECORDING_STOPPED), l.step(60_000, true, Phase.STOPPING)) // stopped (auto or manual)
        assertEquals(emptyList<ErgSignal>(), l.step(60_250, true, Phase.IDLE))
    }

    @Test
    fun thePatternPerSignalIsCorrect() {
        assertEquals(1, ErgSignalPatterns.of(ErgSignal.ROWER_FOUND).size)
        assertEquals(2, ErgSignalPatterns.of(ErgSignal.RECORDING_ACTIVE).size)
        val stop = ErgSignalPatterns.of(ErgSignal.RECORDING_STOPPED)
        assertEquals(1, stop.size); assertTrue(stop[0].ms >= 600) // long
        val lost = ErgSignalPatterns.of(ErgSignal.ERG_LOST)
        assertEquals(3, lost.size); assertTrue(lost.all { it.freqHz < 500 }) // three low tones
        assertTrue(ErgSignalPatterns.of(ErgSignal.ROWER_FOUND)[0].ms < 300) // short
        // all signals short enough not to disturb the recording (< 1.5 s)
        for (s in ErgSignal.entries) assertTrue(ErgSignalPatterns.durationMs(ErgSignalPatterns.of(s)) < 1500)
    }

    @Test
    fun connectionLostGivesThreeLowTonesButOnlyAfterConnected() {
        val l = ErgSignalLogic()
        assertEquals(emptyList<ErgSignal>(), l.step(0, false, Phase.IDLE, conn = false)) // never connected yet: silent
        l.step(1000, false, Phase.IDLE, conn = true)
        assertEquals(listOf(ErgSignal.ERG_LOST), l.step(5000, false, Phase.IDLE, conn = false))
        // flapping: back and gone again within 10 s gives no second signal
        l.step(6000, false, Phase.IDLE, conn = true)
        assertEquals(emptyList<ErgSignal>(), l.step(7000, false, Phase.IDLE, conn = false))
        // after a while yes again
        l.step(20_000, false, Phase.IDLE, conn = true)
        assertEquals(listOf(ErgSignal.ERG_LOST), l.step(30_000, false, Phase.IDLE, conn = false))
    }

    @Test
    fun aFlappingRowerDoesNotBeepEveryTime() {
        val l = ErgSignalLogic()
        var beeps = 0
        var t = 0L
        repeat(8) { i -> beeps += l.step(t, i % 2 == 0, Phase.IDLE).count { it == ErgSignal.ROWER_FOUND }; t += 500 } // 4 s with alternating chosen
        assertEquals(1, beeps)
        // after well over 4 s of silence yes again
        l.step(10_000, false, Phase.IDLE)
        assertEquals(listOf(ErgSignal.ROWER_FOUND), l.step(11_000, true, Phase.IDLE))
    }

    @Test
    fun countdownAbortAndStopWithoutRecordingAreSilent() {
        val l = ErgSignalLogic()
        l.step(0, true, Phase.IDLE)
        l.step(1000, true, Phase.COUNTDOWN)
        assertEquals(emptyList<ErgSignal>(), l.step(2000, true, Phase.IDLE)) // countdown aborted
        // a recording that is stopped manually while still in WAITING does give the long beep (a video was running)
        l.step(3000, true, Phase.WAITING)
        assertEquals(listOf(ErgSignal.RECORDING_STOPPED), l.step(9000, true, Phase.STOPPING))
    }

    @Test
    fun theGeneratedToneHasTheRightLengthAndNoClicks() {
        val p = ErgSignalPatterns.of(ErgSignal.RECORDING_ACTIVE)
        val pcm = ToneSynth.render(p, 22050)
        assertEquals(22050 * (120 + 110 + 120) / 1000, pcm.size)
        assertEquals(0, pcm.first().toInt()) // fade-in: starts at zero
        assertEquals(0, pcm[120 * 22050 / 1000 - 1].toInt()) // fade-out at the end of the first tone
        assertTrue(pcm.maxOf { kotlin.math.abs(it.toInt()) } > 10_000) // audible
        // the silence between the tones is really silent
        val gapStart = 120 * 22050 / 1000
        assertTrue((gapStart until gapStart + 110 * 22050 / 1000).all { pcm[it].toInt() == 0 })
    }
}
