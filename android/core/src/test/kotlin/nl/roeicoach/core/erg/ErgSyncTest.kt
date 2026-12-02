package nl.roeicoach.core.erg

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

class ErgSyncTest {
    // ---- klokfit ----

    private val driftPm = 20e-6
    private fun phoneOfPm(pm: Double) = 5000.0 + (1 + driftPm) * pm

    private fun statusPairs(durationSec: Double, seed: Int, outlierEvery: Int = 0): List<ClockPair> {
        val rnd = Random(seed)
        val out = ArrayList<ClockPair>()
        var k = 0
        var pm = 0.0
        while (pm <= durationSec) {
            var delay = 0.02 + 0.18 * rnd.nextDouble() // Bluetooth-vertraging: alleen positief
            if (outlierEvery > 0 && k % outlierEvery == 0) delay += 2.0
            out += ClockPair(pm, phoneOfPm(pm) + delay)
            pm += 0.5
            k++
        }
        return out
    }

    @Test
    fun klokfitLigtAanDeOnderrandVanDeVertraging() {
        val fit = ErgSync.fitClock(statusPairs(600.0, 1))!!
        for (pm in listOf(0.0, 100.0, 300.0, 599.0)) {
            val err = fit.phoneAt(pm) - phoneOfPm(pm) // minimale vertraging is 20 ms
            assertTrue(err > -0.005 && err < 0.08, "pm=$pm err=$err")
        }
        assertEquals(20.0, fit.driftPpm, 120.0)
        assertTrue(fit.latencyMedianMs > 40.0 && fit.latencyMedianMs < 140.0, "latency ${fit.latencyMedianMs}")
        // en terug
        assertEquals(250.0, fit.deviceAt(fit.phoneAt(250.0)), 1e-9)
    }

    @Test
    fun klokfitIsRobuustTegenTraagBerichten() {
        val fit = ErgSync.fitClock(statusPairs(600.0, 2, outlierEvery = 7))!!
        for (pm in listOf(0.0, 300.0, 599.0)) {
            val err = fit.phoneAt(pm) - phoneOfPm(pm)
            assertTrue(err > -0.01 && err < 0.1, "pm=$pm err=$err")
        }
    }

    @Test
    fun klokfitNegeertEenTerugspringendeApparaatklok() {
        val a = statusPairs(300.0, 3)
        val b = statusPairs(60.0, 4).map { ClockPair(it.deviceSec, it.phoneSec + 10_000.0) } // nieuwe training: tijd begint opnieuw
        val fit = ErgSync.fitClock(a + b)!!
        assertEquals(1, fit.segmentsSkipped)
        assertEquals(a.size, fit.points)
        assertTrue(abs(fit.phoneAt(100.0) - phoneOfPm(100.0)) < 0.08)
        assertNull(ErgSync.fitClock(listOf(ClockPair(1.0, 2.0))))
        assertNull(ErgSync.fitClock(emptyList()))
    }

    @Test
    fun klokfitZonderGenoegPuntenSchatEenHellingVanEen() {
        val fit = ErgSync.fitClock(listOf(ClockPair(0.0, 100.3), ClockPair(1.0, 101.1), ClockPair(2.0, 102.5)))!!
        assertEquals(1.0, fit.slope, 0.0)
        assertTrue(fit.phoneAt(0.0) in 100.1..100.35) // onderrand rond de snelste
    }

    @Test
    fun klokPairsUitSamples() {
        val p = ErgSync.clockPairs(listOf(ErgSample(2_000_000_000L, deviceElapsedSec = 12.5), ErgSample(3_000_000_000L)))
        assertEquals(1, p.size)
        assertEquals(12.5, p[0].deviceSec, 0.0)
        assertEquals(2.0, p[0].phoneSec, 0.0)
    }

    // ---- EXACT ----

    private class Sim(val strokes: List<ErgStroke>, val starts: DoubleArray, val trueVideo: DoubleArray, val clock: ClockFit)

    /**
     * Synthetisch: haalbegin op de PM5-klok (periode ~2,4 s met variatie), PM5-klok 20 ppm op de telefoon, BLE-vertraging 20-200 ms, video = telefoon + `mapVideoOffset`
     * + `trueOffset` + 40 ppm drift. De inpik-tijden hebben +-25 ms ruis.
     */
    private fun sim(n: Int, trueOffset: Double, seed: Int = 7, videoDrift: Double = 40e-6, driveTime: Double = 0.8): Sim {
        val rnd = Random(seed)
        var t = 5.0
        val starts = DoubleArray(n)
        for (k in 0 until n) { starts[k] = t; t += 2.4 + 0.25 * sin(k * 0.37) + (rnd.nextDouble() - 0.5) * 0.1 }
        val clock = ErgSync.fitClock(statusPairs(t + 10, seed + 100))!!
        val ref = phoneOfPm(0.0)
        val trueVideo = DoubleArray(n) { val ph = phoneOfPm(starts[it]); ph + MAP_OFFSET + trueOffset + videoDrift * (ph - ref) }
        val strokes = List(n) { ErgStroke(0L, strokeCount = it, pmTimeSec = starts[it] + driveTime, driveTimeSec = driveTime) }
        return Sim(strokes, starts, trueVideo, clock)
    }

    private val MAP_OFFSET = -5000.0
    private val map = PhoneVideoMap(MAP_OFFSET)

    private fun noisy(video: DoubleArray, seed: Int) = Random(seed).let { r -> video.map { it + (r.nextDouble() - 0.5) * 0.05 } }

    @Test
    fun exactHerstelOffsetEnDriftMetRuisMissendeEnExtraHalen() {
        val n = 220
        val s = sim(n, trueOffset = 0.237)
        // video: ruis, 3 inpikken gemist, 4 extra (fout-positieven, ver van elke echte haal)
        val missingVideo = setOf(17, 18, 90)
        val missingErg = setOf(40, 41, 120)
        val noisyVideo = noisy(s.trueVideo, 1)
        val catches = ArrayList<Pair<Double, Int>>() // (tijd, waarheids-index of -1)
        for (k in 0 until n) if (k !in missingVideo) catches += noisyVideo[k] to k
        for (k in listOf(30, 60, 100, 150)) catches += (s.trueVideo[k] + 1.0) to -1
        catches.sortBy { it.first }
        val ergIdx = (0 until n).filter { it !in missingErg }
        val r = ErgSync.syncExact(ergIdx.map { s.strokes[it] }, s.clock, map, catches.map { it.first })

        // het eindresultaat: elke haal (ook de niet gekoppelde) valt binnen 30 ms van de waarheid, de mediaan binnen 10 ms
        val errs = (0 until n).map { abs(r.videoTimeOfPm(s.starts[it]) - s.trueVideo[it]) }
        assertTrue(errs.max() < 0.03, "max ${errs.max()}")
        assertTrue(errs.sorted()[n / 2] < 0.01, "mediaan ${errs.sorted()[n / 2]}")
        // de som van klokdrift en gevonden drift = 20 + 40 ppm
        assertEquals(60.0, s.clock.driftPpm + r.driftPpm, 25.0)
        assertTrue(abs(r.autoOffsetMs - 237.0) < 80.0, "offset ${r.autoOffsetMs}") // 237 ms min de BLE-onderrand (ca. 30 ms)
        // koppelingen: elk paar hoort bij dezelfde echte haal; alle echte halen zonder gemiste zijn gekoppeld
        assertEquals(n - 6, r.matched)
        for (p in r.pairs) assertEquals(ergIdx[p.ergIndex], catches[p.videoIndex].second)
        assertEquals(0, r.pairs.count { catches[it.videoIndex].second < 0 })
        assertTrue(r.residualSpreadMs in 5.0..40.0, "spreiding ${r.residualSpreadMs}")
        assertEquals(SyncQuality.GOOD, r.quality)
        assertEquals(0.0, r.manualOffsetMs, 0.0)
    }

    @Test
    fun exactZonderDriftHerstelt237ms() {
        val s = sim(80, 0.237, seed = 11, videoDrift = 0.0)
        val r = ErgSync.syncExact(s.strokes, s.clock, map, noisy(s.trueVideo, 2))
        assertEquals(80, r.matched)
        assertEquals(0.0, s.clock.driftPpm + r.driftPpm, 40.0)
        for (k in 0 until 80) assertTrue(abs(r.videoTimeOfPm(s.starts[k]) - s.trueVideo[k]) < 0.03)
    }

    @Test
    fun exactVindtOokEenGroteBeginverschuiving() {
        val s = sim(100, -0.55, seed = 5)
        val r = ErgSync.syncExact(s.strokes, s.clock, map, noisy(s.trueVideo, 3))
        assertEquals(100, r.matched)
        assertTrue(abs(r.videoTimeOfPm(s.starts[50]) - s.trueVideo[50]) < 0.03)
        assertEquals(SyncQuality.GOOD, r.quality)
    }

    @Test
    fun exactHandmatigeSchuifKomtErBovenopZonderDeFitTeVerstoren() {
        val s = sim(60, 0.2, seed = 9)
        val video = noisy(s.trueVideo, 4)
        val a = ErgSync.syncExact(s.strokes, s.clock, map, video)
        val b = ErgSync.syncExact(s.strokes, s.clock, map, video, manualOffsetMs = 120.0)
        assertEquals(a.autoOffsetMs, b.autoOffsetMs, 1e-9)
        assertEquals(a.residualSpreadMs, b.residualSpreadMs, 1e-9)
        assertEquals(a.autoOffsetMs + 120.0, b.totalOffsetMs, 1e-9)
        assertEquals(0.12, b.videoTimeOfPm(100.0) - a.videoTimeOfPm(100.0), 1e-9)
    }

    @Test
    fun exactZonderInpikkenOfMetOnbruikbaarePatronenIsGeenGoedeSync() {
        val s = sim(60, 0.2, seed = 9)
        val none = ErgSync.syncExact(s.strokes, s.clock, map, emptyList())
        assertEquals(SyncQuality.NONE, none.quality)
        assertEquals(0, none.matched)
        // een heel ander tempo: geen betrouwbare sync
        val other = List(60) { s.trueVideo[0] + 0.3 + it * 1.7 }
        assertNotEquals(SyncQuality.GOOD, ErgSync.syncExact(s.strokes, s.clock, map, other).quality)
        // halen zonder drivetijd worden overgeslagen
        val noDrive = ErgSync.syncExact(List(10) { ErgStroke(0L, pmTimeSec = 5.0 + it) }, s.clock, map, s.trueVideo.toList())
        assertEquals(SyncQuality.NONE, noDrive.quality)
    }

    @Test
    fun exactResultaatIsDeterministisch() {
        val s = sim(70, 0.237, seed = 21)
        val v = noisy(s.trueVideo, 5)
        val a = ErgSync.syncExact(s.strokes, s.clock, map, v)
        val b = ErgSync.syncExact(s.strokes, s.clock, map, v)
        assertEquals(a.offsetSec, b.offsetSec, 0.0)
        assertEquals(a.driftPpm, b.driftPpm, 0.0)
        assertEquals(a.matched, b.matched)
    }

    // ---- PER_STROKE ----

    private val perMap = PhoneVideoMap(-500.0 + 0.3) // de telefoon->video-schuif zit er 0,3 s naast

    /** Video-halen (periode ~2,4 s met variatie) en de waargenomen telefoontijden van de tellerstijging op een 1 Hz-raster (+ 40 ms BLE). */
    private class PerSim(val video: List<Double>, val observed: List<Double>)

    private fun perSim(n: Int = 40, phase: Double = 0.37, variation: Double = 0.2): PerSim {
        var t = 3.0
        val v = ArrayList<Double>()
        for (k in 0 until n) { v += t; t += 2.4 + variation * sin(k * 0.5) }
        val obs = v.map { vt ->
            val tp = vt + 500.0
            kotlin.math.ceil(tp - phase) + phase + 0.04
        }
        return PerSim(v, obs)
    }

    @Test
    fun perStrokeHerkentVerschuivingVanTweeHalen() {
        val sim = perSim()
        val erg = sim.observed.drop(2) // de ergometer-registratie begon twee halen later dan de video
        val r = ErgSync.syncPerStrokeTimes(erg, perMap, sim.video)
        assertEquals(2, r.shift)
        assertEquals(38, r.matched)
        for (p in r.pairs) assertEquals(p.ergIndex + 2, p.videoIndex)
        assertEquals(SyncQuality.GOOD, r.quality)
        assertEquals(1.0, r.precisionSec, 0.5)
        assertTrue(r.residualSpreadMs < 600.0, "spreiding ${r.residualSpreadMs}")
        // de telefoon->video-schuif zat er 0,3 s naast en de melding komt gemiddeld een half interval te laat
        assertEquals(-(0.3 + 0.5 + 0.04), r.offsetSec, 0.25)
        assertTrue(r.rateMismatchPct!! < 5.0)
        // de video tijd van een haal ligt binnen de meldprecisie van de echte
        for (p in r.pairs) assertTrue(abs(r.videoTimeOfPhone(erg[p.ergIndex]) - sim.video[p.videoIndex]) < 0.6)
    }

    @Test
    fun perStrokeHerkentVerschuivingAanHetEindEnNegatieveVerschuiving() {
        val sim = perSim()
        val erg = sim.observed.take(35) // video heeft vijf extra halen aan het eind
        val r = ErgSync.syncPerStrokeTimes(erg, perMap, sim.video)
        assertEquals(0, r.shift)
        assertEquals(35, r.matched)
        // de ergometer begon eerder dan de video: video start bij haal 3 van de ergometer
        val r2 = ErgSync.syncPerStrokeTimes(sim.observed, perMap, sim.video.drop(3))
        assertEquals(-3, r2.shift)
        for (p in r2.pairs) assertEquals(p.ergIndex - 3, p.videoIndex)
    }

    @Test
    fun perStrokeMetMissendeHalenAanBeideKanten() {
        val sim = perSim()
        val missErg = setOf(10, 25)
        val missVideo = setOf(17)
        val ergIdx = (2 until 40).filter { it !in missErg } // truth-index = video-index van die haal
        val videoIdx = (0 until 40).filter { it !in missVideo }
        val r = ErgSync.syncPerStrokeTimes(ergIdx.map { sim.observed[it] }, perMap, videoIdx.map { sim.video[it] })
        for (p in r.pairs) assertEquals(ergIdx[p.ergIndex], videoIdx[p.videoIndex])
        assertEquals(38 - 2 - 1, r.matched) // 38 halen in beide, min de gemiste in elk
        assertTrue(r.quality == SyncQuality.GOOD || r.quality == SyncQuality.FAIR)
    }

    @Test
    fun perStrokeMetErgStrokeLijstEnHandmatigeSchuif() {
        val sim = perSim()
        val strokes = sim.observed.drop(2).map { ErgStroke(phoneNanos = (it * 1e9).toLong()) }
        val a = ErgSync.syncPerStroke(strokes, perMap, sim.video)
        val b = ErgSync.syncPerStroke(strokes, perMap, sim.video, manualOffsetMs = -250.0)
        assertEquals(2, a.shift)
        assertEquals(a.offsetSec, b.offsetSec, 1e-9)
        assertEquals(a.totalOffsetMs - 250.0, b.totalOffsetMs, 1e-9)
        assertEquals(-0.25, b.videoTimeOfPhone(600.0) - a.videoTimeOfPhone(600.0), 1e-9)
    }

    @Test
    fun perStrokeMeldtDatDeVerschuivingAlleenOpDeKlokRust_enGeenSyncZonderHalen() {
        val sim = perSim(variation = 0.0) // perfect periodiek: een tweede verschuiving past even goed op de tijden
        val r = ErgSync.syncPerStrokeTimes(sim.observed.drop(2), perMap, sim.video)
        assertTrue(r.shiftIdentifiedByPriorOnly)
        assertEquals(2, r.shift) // de klok kiest toch de dichtstbijzijnde
        assertEquals(SyncQuality.NONE, ErgSync.syncPerStrokeTimes(emptyList(), perMap, sim.video).quality)
        assertEquals(SyncQuality.NONE, ErgSync.syncPerStrokeTimes(sim.observed, perMap, listOf(1.0)).quality)
    }

    @Test
    fun perStrokeMetEenAfwijkendTempoIsGeenGoedeSync() {
        val sim = perSim()
        // de ergometertijden lopen 25% langzamer dan de video: de koppeling houdt maar een stukje stand
        val fast = sim.observed.map { 700.0 + (it - 500.0) * 1.25 }
        val r = ErgSync.syncPerStrokeTimes(fast, PhoneVideoMap(-700.0), sim.video)
        assertNotEquals(SyncQuality.GOOD, r.quality)
    }
}
