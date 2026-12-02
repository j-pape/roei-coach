package nl.roeicoach.video

import nl.roeicoach.video.AutoSelector.Candidate
import nl.roeicoach.video.AutoSelector.Status
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.PI
import kotlin.math.sin

class AutoSelectorTest {
    private fun person(x: Double = 0.5, y: Double = 0.5, torso: Double = 0.2, vis: Double = 0.9) = Candidate(x, y, torso, vis)

    /** Voert `seconds` seconden personen in op 3 Hz; `gen(t)` geeft de personen op tijd t. Geeft de laatste status. */
    private fun run(sel: AutoSelector, seconds: Double, strokes: List<Double> = emptyList(), gen: (Double) -> List<Candidate>): Status {
        var st: Status = Status.NoPerson
        var t = 0.0
        while (t <= seconds + 1e-9) { st = sel.update(t, gen(t), strokes); if (st is Status.Chosen) return st; t += 1.0 / 3 }
        return st
    }

    @Test
    fun eenPersoonWordtGekozenNaEenSecondeStabiel() {
        val sel = AutoSelector()
        val early = run(sel, 0.5) { listOf(person()) }
        assertTrue(early is Status.Stabilizing)
        assertEquals(0.5 / 1.0, (early as Status.Stabilizing).progress, 0.2)
        val st = run(AutoSelector(), 1.5) { listOf(person(0.45, 0.55)) }
        assertTrue(st is Status.Chosen)
        assertEquals(0.45, (st as Status.Chosen).x, 1e-9)
        assertEquals(1, st.count)
    }

    @Test
    fun nietsOfOnbruikbarePersonenGeeftNooitEenKeuze() {
        assertEquals(Status.NoPerson, run(AutoSelector(), 3.0) { emptyList() })
        // te klein (ver weg) en slecht zichtbaar tellen niet mee
        assertEquals(Status.NoPerson, run(AutoSelector(), 3.0) { listOf(person(torso = 0.02)) })
        assertEquals(Status.NoPerson, run(AutoSelector(), 3.0) { listOf(person(vis = 0.2)) })
    }

    @Test
    fun eenSpoorMetEenGroterGatStartOpnieuw() {
        val sel = AutoSelector()
        run(sel, 0.7) { listOf(person()) } // 0,7 s gezien
        sel.update(2.5, emptyList()) // 1,8 s weg: spoor vervalt
        val st = sel.update(2.8, listOf(person()))
        assertTrue(st is Status.Stabilizing) // begint opnieuw, nog geen seconde
        assertTrue(run(AutoSelector(), 1.2) { t -> if (t in 0.4..0.7) emptyList() else listOf(person()) } is Status.Chosen) // een kort gat (< 0,8 s) mag
    }

    @Test
    fun metBewegingOpZijnPlaatsBlijftHetzelfdeSpoor() {
        // het midden verschuift binnen de poort per ronde: één spoor, dus gekozen
        val st = run(AutoSelector(), 2.0) { t -> listOf(person(x = 0.5 + 0.03 * sin(2 * PI * t / 2.4))) }
        assertTrue(st is Status.Chosen)
        assertEquals(1, (st as Status.Chosen).count)
    }

    @Test
    fun tweeGelijkePersonenGevenGeenKeuze() {
        val st = run(AutoSelector(), 4.0) { listOf(person(0.3), person(0.7)) }
        assertTrue(st is Status.Ambiguous, st.toString())
        assertEquals(2, (st as Status.Ambiguous).count)
    }

    @Test
    fun deGrotereCentraleDieBeweegtWintVanEenToeschouwer() {
        // roeier: groot, midden, beweegt; toeschouwer: kleiner, aan de rand, staat stil
        val st = run(AutoSelector(), 4.0) { t -> listOf(person(0.5 + 0.04 * sin(2 * PI * t / 2.4), torso = 0.22), person(0.88, torso = 0.12)) }
        assertTrue(st is Status.Chosen, st.toString())
        assertEquals(0.5, (st as Status.Chosen).x, 0.06)
        assertEquals(2, st.count)
    }

    @Test
    fun deHalenVanDeErgometerKiezenTussenTweeEvenGroteBewegers() {
        val period = 2.4
        // A: keerpunten (x-extremen) op de halen; B: even groot, zelfde periode maar een halve cyclus verschoven
        val strokes = (0..4).map { 0.6 + it * period / 2 } // halen op de extremen van A: sin(2 pi (t-0.6)/2.4 + ...) hieronder
        fun a(t: Double) = 0.35 + 0.04 * sin(2 * PI * (t - 0.6) / period + PI / 2) // extremum op 0,6; 1,8; 3,0; ...
        fun b(t: Double) = 0.65 + 0.04 * sin(2 * PI * (t - 0.6) / period) // extremen 0,6 s ernaast
        val st = run(AutoSelector(), 6.0, strokes) { t -> listOf(person(a(t)), person(b(t))) }
        assertTrue(st is Status.Chosen, st.toString())
        assertEquals(0.35, (st as Status.Chosen).x, 0.06)
        // zonder halen is er geen winnaar
        assertTrue(run(AutoSelector(), 6.0) { t -> listOf(person(a(t)), person(b(t))) } is Status.Ambiguous)
    }

    @Test
    fun resetWistDeSporen() {
        val sel = AutoSelector()
        run(sel, 0.9) { listOf(person()) }
        sel.reset()
        assertTrue(sel.update(1.0, listOf(person())) is Status.Stabilizing)
    }
}
