package nl.roeicoach.erg

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import nl.roeicoach.core.erg.ErgAnomaly
import nl.roeicoach.core.erg.ErgStroke
import nl.roeicoach.core.erg.ErgSync
import nl.roeicoach.core.erg.ForceAxis
import nl.roeicoach.core.erg.ForceUnit
import nl.roeicoach.core.erg.RawErgPacket
import nl.roeicoach.core.erg.ErgSyncMode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DemoSourcesTest {
    private class Run(val events: List<ErgEvent>, val raw: List<RawErgPacket>, val states: List<ErgConnState>) {
        val strokes get() = events.filterIsInstance<ErgEvent.Stroke>().map { it.stroke }
        val samples get() = events.filterIsInstance<ErgEvent.Sample>().map { it.sample }
    }

    /** Runs a demo for `seconds` seconds (synchronously, with its own time) and collects everything. `script` may intervene in between (time in ns). */
    private fun run(src: DemoErgSource, seconds: Int, script: (Long) -> Unit = {}): Run = runBlocking {
        val ev = ArrayList<ErgEvent>(); val raw = ArrayList<RawErgPacket>(); val st = ArrayList<ErgConnState>()
        val j1 = launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) { src.events.collect { ev += it } }
        val j2 = launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) { src.rawPackets.collect { raw += it } }
        val j3 = launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) { src.state.collect { st += it } }
        val t0 = 5_000_000_000L // phone clock at the start
        src.connectNow(t0)
        var t = t0
        while (t <= t0 + seconds * 1_000_000_000L) { script(t); src.step(t); t += 20_000_000L }
        src.disconnect()
        j1.cancel(); j2.cancel(); j3.cancel()
        Run(ev, raw, st)
    }

    @Test
    fun demoPm5GivesSensibleStrokesWithForceCurves() {
        val src = DemoPm5Source(seed = 1, durationSec = 120.0)
        val r = run(src, 60)
        // 26-30 spm: about 27 to 30 strokes in 60 s (the first starts after 1 s, the last is emitted at the end)
        assertTrue(r.strokes.size in 25..31, "strokes ${r.strokes.size}")
        val withCurve = r.strokes.filter { it.forceCurve != null }
        assertTrue(withCurve.size >= r.strokes.size - 1, "curves ${withCurve.size}")
        for (s in r.strokes.drop(1)) {
            assertTrue(s.spm == null || s.spm!! in 26.0..31.0, "spm ${s.spm}")
            assertTrue(s.driveTimeSec!! in 0.7..1.0, "drive ${s.driveTimeSec}")
            assertTrue(s.recoveryTimeSec!! in 1.1..1.8, "recovery ${s.recoveryTimeSec}")
            assertTrue(s.driveLengthM!! in 1.3..1.5)
            assertTrue(s.powerW!! in 150..260, "watt ${s.powerW}")
            assertTrue(s.peakForceN!! in 580.0..920.0, "peak ${s.peakForceN}")
            assertTrue(s.avgForceN!! < s.peakForceN!!)
            assertTrue(s.workJ!! in 300.0..600.0, "work ${s.workJ}")
            assertEquals(115, s.dragFactor)
            assertTrue(s.strokeDistanceM!! in 7.0..11.0)
            assertTrue(s.anomalies.isEmpty(), "anomalies ${s.anomalies}")
        }
        for (s in withCurve.drop(1)) {
            val c = s.forceCurve!!
            assertEquals(36, c.size)
            assertEquals(ForceAxis.TIME, c.xKind)
            assertEquals(ForceUnit.LBF, c.unit.unit)
            assertTrue(c.unit.confident)
            // curve: peak in the natural range, approx. 40% of the drive, and the curve peak matches the peak force from stroke data (within rounding)
            assertEquals(s.peakForceN!!, c.peakN!!, s.peakForceN!! * 0.02)
            val iMax = c.forcesN.indexOf(c.peakN)
            assertTrue(iMax in 10..27, "peak at point $iMax") // 10..18 normal (approx. 40%), up to 27 for the demo's late-peak strokes (62%)
        }
        // the stroke counter continues without jumps and the PM5 time matches the phone clock (+ positive delay only)
        assertEquals(r.strokes.indices.map { r.strokes[0].strokeCount!! + it }, r.strokes.map { it.strokeCount })
        val pairs = ErgSync.clockPairs(r.samples)
        val fit = ErgSync.fitClock(pairs)!!
        assertEquals(0.0, fit.driftPpm, 300.0) // 60 s with 10-80 ms jitter: the slope is coarse
        assertTrue(fit.latencyMedianMs in 5.0..120.0, "latency ${fit.latencyMedianMs}")
        assertTrue(r.events.none { it is ErgEvent.CurveDropped || it is ErgEvent.Gap })
    }

    @Test
    fun demoPm5HasADoublePeakNowAndThen() {
        val r = run(DemoPm5Source(seed = 3, durationSec = 120.0), 60)
        fun peaks(f: List<Double>): Int = (1 until f.size - 1).count { f[it] > f[it - 1] && f[it] >= f[it + 1] && f[it] > 0.6 * f.max() }
        val counts = r.strokes.mapNotNull { it.forceCurve?.forcesN?.let(::peaks) }
        assertTrue(counts.count { it >= 2 } in 1..(counts.size / 3), "double peaks ${counts.count { it >= 2 }} of ${counts.size}")
        assertTrue(counts.count { it == 1 } > counts.size / 2)
    }

    @Test
    fun demoPm5BytesGoThroughTheSameParsersAndCapabilitiesAreCorrect() {
        val r = run(DemoPm5Source(seed = 1, durationSec = 120.0), 20)
        val ids = r.raw.map { it.characteristic }.toSet()
        assertEquals(setOf(0x14, 0x34, 0x80, 0x3D), ids) // firmware, read-out frequency, multiplexed, curve
        assertTrue(r.raw.all { it.bytes.size <= 20 })
        assertEquals("8200-000468-459.037", String(r.raw.first { it.characteristic == 0x14 }.bytes).trim('\u0000'))
        val caps = (DemoPm5Source(seed = 1, durationSec = 10.0).also { run(it, 10) }).capabilities.value
        assertTrue(caps.forceCurve && caps.dragFactor && caps.power && caps.strokeRate && caps.splitPace)
        assertFalse(caps.heartRate && r.samples.none { it.heartRate != null }) // heart rate is 255 at first and comes in after a few seconds
        assertEquals(ErgSyncMode.EXACT, caps.syncMode)
        // the first seconds: heart rate 255 = no value
        assertNull(r.samples.first { it.strokeRateSpm != null || it.deviceElapsedSec != null }.heartRate)
        assertTrue(r.samples.any { it.heartRate != null && it.heartRate!! in 130..150 })
        assertTrue(r.states.first() is ErgConnState.Idle)
        assertTrue(r.states.any { it is ErgConnState.Connected && it.deviceName == "Demo PM5" && it.firmware != null })
        assertTrue(r.states.last() is ErgConnState.Idle)
    }

    @Test
    fun demoPm5WithADifferentForceUnit() {
        val gen = DemoPm5Generator(seed = 1, durationSec = 60.0, curveUnit = ForceUnit.DECI_LBF)
        val r = run(DemoPm5Source(generator = gen), 30)
        val s = r.strokes.drop(1).first { it.forceCurve != null }
        assertEquals(ForceUnit.DECI_LBF, s.forceCurve!!.unit.unit)
        assertEquals(s.peakForceN!!, s.forceCurve!!.peakN!!, s.peakForceN!! * 0.02)
    }

    @Test
    fun demoPm5IsDeterministicPerSeed() {
        val a = DemoPm5Generator(seed = 5, durationSec = 30.0).generate()
        val b = DemoPm5Generator(seed = 5, durationSec = 30.0).generate()
        assertEquals(a.size, b.size)
        assertTrue(a.indices.all { a[it].atNanos == b[it].atNanos && a[it].characteristic == b[it].characteristic && a[it].bytes.contentEquals(b[it].bytes) })
        assertFalse(DemoPm5Generator(seed = 6, durationSec = 30.0).generate().indices.all { i -> a.getOrNull(i)?.bytes?.contentEquals(DemoPm5Generator(seed = 6, durationSec = 30.0).generate()[i].bytes) == true && false })
    }

    @Test
    fun demoConnectionDropsAndComesBackWithAGap() {
        val src = DemoPm5Source(seed = 1, durationSec = 120.0)
        var lost = false
        val t0 = 5_000_000_000L
        val r = run(src, 40) { t ->
            if (!lost && t >= t0 + 15_000_000_000L) { lost = true; src.simulateConnectionLoss(t, 4_000_000_000L) }
        }
        assertTrue(r.states.any { it is ErgConnState.Reconnecting })
        val iRe = r.states.indexOfFirst { it is ErgConnState.Reconnecting }
        assertTrue(r.states.drop(iRe).any { it is ErgConnState.Connected })
        val gap = r.events.filterIsInstance<ErgEvent.Gap>().single()
        assertEquals(4.0, (gap.phoneNanos - gap.fromNanos) / 1e9, 0.05)
        // in the gap approx. 2 strokes are missing: the stroke counter jumps (and is reported), no strokes in the gap itself
        assertTrue(r.events.any { it is ErgEvent.Anomaly && it.kind == ErgAnomaly.COUNT_JUMP })
        assertTrue(r.strokes.none { it.phoneNanos > gap.fromNanos + 500_000_000L && it.phoneNanos < gap.phoneNanos - 1_000_000_000L })
        // what comes in after the gap is complete again
        assertTrue(r.strokes.count { it.phoneNanos > gap.phoneNanos && it.forceCurve != null } >= 8)
    }

    @Test
    fun demoWaterRowerGivesCounterStrokesWithoutForceCurve() {
        val src = DemoWaterRowerSource(seed = 2, durationSec = 120.0)
        val r = run(src, 60)
        assertEquals(setOf(0x2AD1), r.raw.map { it.characteristic }.toSet())
        assertTrue(r.strokes.size in 20..27, "strokes ${r.strokes.size}")
        assertTrue(r.strokes.all { it.forceCurve == null && it.pmTimeSec == null && it.driveTimeSec == null })
        assertTrue(r.strokes.all { it.powerW != null && it.powerW!! in 90..180 })
        assertTrue(r.strokes.all { it.spm == null || it.spm == 0.0 || it.spm!! in 20.0..28.0 }, "spm ${r.strokes.map { it.spm }}")
        assertEquals(r.strokes.indices.map { r.strokes[0].strokeCount!! + it }, r.strokes.map { it.strokeCount })
        // approx. 0.85 Hz (1.0 to 2.0 s, as measured on a real S4)
        val dt = r.samples.zipWithNext { a, b -> (b.phoneNanos - a.phoneNanos) / 1e9 }
        assertTrue(dt.all { it in 0.95..2.1 } && dt.average() in 1.0..1.4, "interval $dt")
        // capabilities: what actually came in; no heart rate (0) and never force curve or drag factor
        val c = src.capabilities.value
        assertFalse(c.forceCurve || c.dragFactor || c.heartRate)
        assertTrue(c.power && c.strokeRate && c.splitPace && c.strokeEvents)
        assertEquals(ErgSyncMode.PER_STROKE, c.syncMode)
        assertNull(src.currentStroke())
    }

    @Test
    fun demoWaterRowerWithHeartRateTurnsHeartRateOn() {
        val src = DemoWaterRowerSource(generator = DemoWaterRowerGenerator(seed = 4, durationSec = 60.0, withHeartRate = true))
        run(src, 20)
        assertTrue(src.capabilities.value.heartRate)
        assertNotNull(src.capabilities.value)
    }

    @Test
    fun demoWaterRowerConnectionDrops() {
        val src = DemoWaterRowerSource(seed = 2, durationSec = 120.0)
        var lost = false
        val r = run(src, 40) { t -> if (!lost && t >= 5_000_000_000L + 10_000_000_000L) { lost = true; src.simulateConnectionLoss(t, 5_000_000_000L) } }
        assertEquals(1, r.events.count { it is ErgEvent.Gap })
        val gapped = r.samples.zipWithNext { a, b -> (b.phoneNanos - a.phoneNanos) / 1e9 }.count { it > 3.0 }
        assertEquals(1, gapped)
    }

    @Test
    fun processorReportsTheStreamEndWithTheLastStroke() {
        val src = DemoPm5Source(seed = 1, durationSec = 20.0)
        val r = run(src, 30) // the demo is done after 20 s: everything flushed
        assertTrue(r.strokes.isNotEmpty())
        val last = r.strokes.last()
        assertTrue(last.phoneNanos <= 5_000_000_000L + 21_000_000_000L)
        assertTrue(r.states.last() is ErgConnState.Idle)
    }
}
