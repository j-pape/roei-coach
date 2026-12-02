package nl.roeicoach.erg

import nl.roeicoach.erg.ErgRecordFlow.Phase
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ErgSignalsTest {
    private fun ErgSignalLogic.step(t: Long, chosen: Boolean, phase: Phase, conn: Boolean = true) = update(t, chosen, phase, conn)

    @Test
    fun deSignalenVolgenDeStatemachine() {
        val l = ErgSignalLogic()
        assertEquals(emptyList<ErgSignal>(), l.step(0, false, Phase.IDLE))
        assertEquals(listOf(ErgSignal.ROWER_FOUND), l.step(1000, true, Phase.IDLE)) // roeier gevonden
        assertEquals(emptyList<ErgSignal>(), l.step(1250, true, Phase.IDLE)) // geen herhaling
        l.step(2000, true, Phase.WAITING) // start: geen signaal (de video loopt, wachten op de eerste haal)
        assertEquals(listOf(ErgSignal.RECORDING_ACTIVE), l.step(9000, true, Phase.ACTIVE)) // eerste haal: dubbele piep
        assertEquals(emptyList<ErgSignal>(), l.step(9250, true, Phase.ACTIVE))
        assertEquals(listOf(ErgSignal.RECORDING_STOPPED), l.step(60_000, true, Phase.STOPPING)) // gestopt (auto of handmatig)
        assertEquals(emptyList<ErgSignal>(), l.step(60_250, true, Phase.IDLE))
    }

    @Test
    fun hetPatroonPerSignaalKlopt() {
        assertEquals(1, ErgSignalPatterns.of(ErgSignal.ROWER_FOUND).size)
        assertEquals(2, ErgSignalPatterns.of(ErgSignal.RECORDING_ACTIVE).size)
        val stop = ErgSignalPatterns.of(ErgSignal.RECORDING_STOPPED)
        assertEquals(1, stop.size); assertTrue(stop[0].ms >= 600) // lang
        val lost = ErgSignalPatterns.of(ErgSignal.ERG_LOST)
        assertEquals(3, lost.size); assertTrue(lost.all { it.freqHz < 500 }) // drie lage tonen
        assertTrue(ErgSignalPatterns.of(ErgSignal.ROWER_FOUND)[0].ms < 300) // kort
        // alle signalen kort genoeg om de opname niet te storen (< 1,5 s)
        for (s in ErgSignal.entries) assertTrue(ErgSignalPatterns.durationMs(ErgSignalPatterns.of(s)) < 1500)
    }

    @Test
    fun verbindingWegGeeftDrieLageTonenMaarAlleenNaVerbonden() {
        val l = ErgSignalLogic()
        assertEquals(emptyList<ErgSignal>(), l.step(0, false, Phase.IDLE, conn = false)) // nog nooit verbonden: stil
        l.step(1000, false, Phase.IDLE, conn = true)
        assertEquals(listOf(ErgSignal.ERG_LOST), l.step(5000, false, Phase.IDLE, conn = false))
        // flapperen: terug en weer weg binnen 10 s geeft geen tweede signaal
        l.step(6000, false, Phase.IDLE, conn = true)
        assertEquals(emptyList<ErgSignal>(), l.step(7000, false, Phase.IDLE, conn = false))
        // na een tijd wel weer
        l.step(20_000, false, Phase.IDLE, conn = true)
        assertEquals(listOf(ErgSignal.ERG_LOST), l.step(30_000, false, Phase.IDLE, conn = false))
    }

    @Test
    fun eenFlapperendeRoeierGeeftNietTelkensEenPiep() {
        val l = ErgSignalLogic()
        var beeps = 0
        var t = 0L
        repeat(8) { i -> beeps += l.step(t, i % 2 == 0, Phase.IDLE).count { it == ErgSignal.ROWER_FOUND }; t += 500 } // 4 s met wisselend gekozen
        assertEquals(1, beeps)
        // na ruim 4 s stilte wel weer
        l.step(10_000, false, Phase.IDLE)
        assertEquals(listOf(ErgSignal.ROWER_FOUND), l.step(11_000, true, Phase.IDLE))
    }

    @Test
    fun aftellenAfbrekenEnStopZonderOpnameZijnStil() {
        val l = ErgSignalLogic()
        l.step(0, true, Phase.IDLE)
        l.step(1000, true, Phase.COUNTDOWN)
        assertEquals(emptyList<ErgSignal>(), l.step(2000, true, Phase.IDLE)) // aftelling afgebroken
        // een opname die al in WAITING handmatig wordt gestopt, geeft wel de lange piep (er liep een video)
        l.step(3000, true, Phase.WAITING)
        assertEquals(listOf(ErgSignal.RECORDING_STOPPED), l.step(9000, true, Phase.STOPPING))
    }

    @Test
    fun deGegenereerdeToonHeeftDeJuisteLengteEnGeenKlikken() {
        val p = ErgSignalPatterns.of(ErgSignal.RECORDING_ACTIVE)
        val pcm = ToneSynth.render(p, 22050)
        assertEquals(22050 * (120 + 110 + 120) / 1000, pcm.size)
        assertEquals(0, pcm.first().toInt()) // fade-in: begint bij nul
        assertEquals(0, pcm[120 * 22050 / 1000 - 1].toInt()) // fade-out aan het eind van de eerste toon
        assertTrue(pcm.maxOf { kotlin.math.abs(it.toInt()) } > 10_000) // hoorbaar
        // de stilte tussen de tonen is echt stil
        val gapStart = 120 * 22050 / 1000
        assertTrue((gapStart until gapStart + 110 * 22050 / 1000).all { pcm[it].toInt() == 0 })
    }
}
