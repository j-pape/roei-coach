package nl.roeicoach.erg

import nl.roeicoach.core.erg.ForceUnit
import nl.roeicoach.core.erg.LBF_TO_N
import nl.roeicoach.core.erg.Pm5
import nl.roeicoach.core.erg.Ftms
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/** Een bericht dat `atNanos` na de start van de demo bij de telefoon aankomt (inclusief Bluetooth-vertraging; alleen positief). */
class TimedPacket(val atNanos: Long, val characteristic: Int, val bytes: ByteArray)

private fun ns(sec: Double) = (sec * 1e9).toLong()

/**
 * Krachtcurve (N) over `n` punten: snelle stijging, piek op `peakAt` (standaard 40% van de drive), daarna uitlopen; `doublePeak` geeft een dal op 52% met een tweede piek op 70%
 * (een echte dubbele piek, geen schouder); `peakAt` ca. 0,62 geeft een late piek.
 */
fun demoForceCurveN(n: Int, peakN: Double, doublePeak: Boolean, peakAt: Double = 0.4): List<Double> {
    val shape = List(n) { i ->
        val x = (i + 0.5) / n
        var f = if (x < peakAt) sin(PI / 2 * x / peakAt).pow(1.3) else cos(PI / 2 * (x - peakAt) / (1 - peakAt)).pow(1.1)
        if (doublePeak) f = f * (1.0 - 0.30 * exp(-((x - 0.52) / 0.06).pow(2))) + 0.18 * exp(-((x - 0.70) / 0.07).pow(2))
        max(0.0, f)
    }
    // het maximum van de curve is precies de piekkracht uit de stroke data (de eenheidscontrole van de assembler vergelijkt die twee)
    val top = shape.max()
    return shape.map { it / top * peakN }
}

/**
 * Een PM5 op een ergometer, ca. 26-30 slagen per minuut, als echte bytes zoals de app ze via 0x0080 (statussen en stroke data gemultiplexed) en 0x003D (krachtcurve) krijgt, plus de
 * firmware (0x0014) en het terugleze van de uitleesfrequentie (0x0034). Per haal: stroke data aan het einde van de drive (dan 0x0036 en de curve) en nogmaals aan het einde van de
 * recovery. Deterministisch per `seed`. `curveUnit` bepaalt of de curvepunten in lbf of in 0,1 lbf staan (de echte eenheid is onzeker).
 */
class DemoPm5Generator(
    val seed: Int = 1, val durationSec: Double = 3600.0, val baseSpm: Double = 28.0, val curveUnit: ForceUnit = ForceUnit.LBF, val doublePeakEvery: Int = 7,
    /** Elke `lateModulo`-e haal (k % lateModulo == 1) krijgt een late piek (op 62% van de drive); 0 = nooit. Voor de bevindingen van de gecombineerde analyse in de demo. */
    val lateModulo: Int = 5,
    /** Vaste begintijden van de halen (s, op de demo-klok): voor een demo-log dat op de inpikken van een echte video-analyse past (debug en end-to-end tests); null = eigen ritme. */
    val strokeStarts: List<Double>? = null,
) {
    fun generate(): List<TimedPacket> {
        val rnd = Random(seed)
        val out = ArrayList<TimedPacket>()
        val pm0 = 12.34 // PM5-tijd bij de start van de demo (s)
        fun cs(t: Double) = (((pm0 + t) * 100).roundToInt()) and 0xFFFFFF
        fun add(t: Double, delay: Double, ch: Int, b: ByteArray) { out += TimedPacket(ns(t + delay), ch, b) }
        fun bleDelay() = 0.010 + 0.070 * rnd.nextDouble()

        add(0.0, 0.05, Pm5.FIRMWARE_REVISION, "8200-000468-459.037".encodeToByteArray().copyOf(20))
        add(0.0, 0.10, Pm5.SAMPLE_RATE, byteArrayOf(2))

        var distDm = 0
        var count = 0
        var t = 1.0
        var prevRecovery = 0
        var prevStrokeDistCm = 0
        var power = 190
        var speed = 4.0
        var statusT = 0.0
        val strokeTimes = ArrayList<Triple<Double, Double, Int>>() // (catch, T, stroke)
        // eerst de halen plannen (de statusberichten gebruiken de snelheid en het vermogen van de lopende haal)
        data class S(val k: Int, val start: Double, val period: Double, val drive: Double, val peakN: Double, val power: Int, val speed: Double, val late: Boolean)
        val strokes = ArrayList<S>()
        fun plan(k: Int, start: Double, period: Double) {
            val drive = period * (0.40 + (rnd.nextDouble() - 0.5) * 0.04)
            val peak = (760.0 + 90.0 * sin(k * 0.31) + (rnd.nextDouble() - 0.5) * 80.0).coerceIn(600.0, 900.0)
            val p = (175 + (peak - 600) / 300.0 * 55 + (rnd.nextDouble() - 0.5) * 8).roundToInt()
            strokes += S(k, start, period, drive, peak, p, (p / 2.8).pow(1.0 / 3.0), lateModulo > 0 && k % lateModulo == 1)
        }
        val starts = strokeStarts
        if (starts != null) {
            for (i in starts.indices) {
                val period = if (i + 1 < starts.size) starts[i + 1] - starts[i] else if (i > 0) starts[i] - starts[i - 1] else 2.4
                plan(i + 1, starts[i], period.coerceIn(1.2, 6.0))
            }
        } else {
            var k = 0
            while (t < durationSec) {
                k++
                val spm = (baseSpm + 2.0 * sin(k * 0.21) + (rnd.nextDouble() - 0.5) * 1.4).coerceIn(26.0, 30.0)
                val period = 60.0 / spm
                plan(k, t, period)
                t += period
            }
        }
        fun strokeAt(time: Double): S? = strokes.lastOrNull { it.start <= time }

        for (s in strokes) {
            val driveEnd = s.start + s.drive
            val recovery = s.period - s.drive
            count = s.k
            val peakRaw = (s.peakN / LBF_TO_N * 10).roundToInt()
            val avgRaw = (peakRaw * 0.55).roundToInt()
            val work = (s.power * s.period * 10).roundToInt()
            val driveLen = (136 + (s.k % 5)).coerceAtMost(255)
            val strokeDistCm = (s.speed * s.period * 100).roundToInt()
            distDm += (s.speed * s.period * 10).roundToInt()
            val d = bleDelay()
            // einde drive: de vorige recovery en haalafstand staan er nog in
            add(driveEnd, d, Pm5.MULTIPLEXED, ErgEncode.pm5Muxed(0x35, ErgEncode.pm5Stroke(cs(driveEnd), distDm, driveLen, (s.drive * 100).roundToInt(), prevRecovery, prevStrokeDistCm, peakRaw, avgRaw, work, count, true)))
            add(driveEnd, d + 0.04, Pm5.MULTIPLEXED, ErgEncode.pm5Muxed(0x36, ErgEncode.pm5AddStroke(cs(driveEnd), s.power, s.power * 4 + 300, count, work, true)))
            val curveN = demoForceCurveN(36, s.peakN, doublePeakEvery > 0 && s.k % doublePeakEvery == 0, if (s.late) 0.62 else 0.4)
            val unit = if (curveUnit == ForceUnit.LBF) 1.0 / LBF_TO_N else 10.0 / LBF_TO_N
            val pts = curveN.map { (it * unit).roundToInt() }
            val cd = bleDelay()
            ErgEncode.pm5CurvePackets(pts).forEachIndexed { i, b -> add(driveEnd + 0.12, cd + i * 0.03, Pm5.FORCE_CURVE, b) }
            // einde recovery: dezelfde haalteller, nu met recovery en haalafstand
            prevRecovery = (recovery * 100).roundToInt()
            prevStrokeDistCm = strokeDistCm
            add(s.start + s.period - 0.05, bleDelay(), Pm5.MULTIPLEXED, ErgEncode.pm5Muxed(0x35, ErgEncode.pm5Stroke(cs(s.start + s.period - 0.05), distDm, driveLen, (s.drive * 100).roundToInt(), prevRecovery, strokeDistCm, peakRaw, avgRaw, work, count, true)))
        }
        // statusberichten elke 250 ms (0x0031 en 0x0032), elke seconde 0x0033; hartslag is eerst 255 (geen band-signaal) en dan ca. 140
        var n = 0
        statusT = 0.2
        val endSec = if (starts != null) (starts.lastOrNull() ?: 0.0) + 4.0 else durationSec
        while (statusT < endSec) {
            val s = strokeAt(statusT)
            val pw = s?.power ?: power
            val sp = s?.speed ?: speed
            val pace = (500.0 / sp * 100).roundToInt()
            val spm = if (s == null) 0 else (60.0 / s.period).roundToInt()
            val hr = if (statusT < 6.0) 255 else (140 + 6 * sin(statusT / 30)).roundToInt()
            val driving = s != null && statusT - s.start < s.drive
            add(statusT, bleDelay(), Pm5.MULTIPLEXED, ErgEncode.pm5Muxed(0x31, ErgEncode.pm5General(cs(statusT), (sp * statusT * 10).roundToInt(), if (driving) 2 else 4, 115)))
            add(statusT, bleDelay(), Pm5.MULTIPLEXED, ErgEncode.pm5Muxed(0x32, ErgEncode.pm5Add1(cs(statusT), (sp * 1000).roundToInt(), spm, hr, pace, pace + 150, pw, true)))
            if (n % 4 == 0) add(statusT, bleDelay(), Pm5.MULTIPLEXED, ErgEncode.pm5Muxed(0x33, ErgEncode.pm5Add2(cs(statusT), pw, (statusT * 0.2).roundToInt(), pace + 100, pw, true)))
            n++
            statusT += 0.25
        }
        out.sortBy { it.atNanos }
        return out
    }
}

/**
 * Een WaterRower met ComModule als FTMS Rower Data (flags 0x0B2C): ca. 0,85 berichten per seconde (zoals een echte S4) met de haalteller, tempo, pace en vermogen; de tijd op het apparaat loopt in hele
 * seconden. `withHeartRate` = false geeft hartslag 0 ("geen"). Deterministisch per `seed`.
 */
class DemoWaterRowerGenerator(
    val seed: Int = 2, val durationSec: Double = 3600.0, val baseSpm: Double = 24.0, val withHeartRate: Boolean = false,
    /** Vaste tijden van de halen (s, op de demo-klok): de teller gaat 0,6 s na zo'n tijd omhoog (zoals de S4 telt na de haal); null = eigen ritme. */
    val strokeTimes: List<Double>? = null,
) {
    fun generate(): List<TimedPacket> {
        val rnd = Random(seed)
        val out = ArrayList<TimedPacket>()
        // halen: de tijden waarop de teller omhoog gaat
        val catches = ArrayList<Double>()
        var t = 1.3
        var k = 0
        if (strokeTimes != null) catches += strokeTimes.map { it + 0.6 }
        else while (t < durationSec) { catches += t; k++; t += 60.0 / (baseSpm + 2.5 * sin(k * 0.17) + (rnd.nextDouble() - 0.5)) }
        val endSec = if (strokeTimes != null) (strokeTimes.lastOrNull() ?: 0.0) + 5.0 else durationSec
        var sec = 1.0
        var dist = 0.0
        var kcal = 0.0
        while (sec < endSec) {
            val count = catches.count { it <= sec }
            val spm = if (count >= 2) 60.0 / (catches[count - 1] - catches[count - 2]) else 0.0
            val power = if (count == 0) 0 else (130 + 25 * sin(sec / 7.0) + (rnd.nextDouble() - 0.5) * 10).roundToInt()
            val speed = (power / 2.8).pow(1.0 / 3.0)
            dist += speed
            kcal += power * 4.0 / 1000.0 / 4.184 * 3.6 // grove schatting; alleen een plausibel getal
            val pace = if (power > 0) min(0xFFFE, (500.0 / speed).roundToInt()) else 0
            val hr = if (withHeartRate) (135 + 5 * sin(sec / 20)).roundToInt() else 0
            val bytes = ErgEncode.ftmsComModule(spm, count, dist.roundToInt(), pace, power, kcal.roundToInt(), (power * 3.4).roundToInt(), (power * 3.4 / 60).roundToInt(), hr, sec.roundToInt())
            // het apparaat meldt ca. elke seconde; de ontvangst heeft Bluetooth-jitter (alleen positieve vertraging)
            out += TimedPacket(ns(sec + 0.01 + 0.09 * rnd.nextDouble()), Ftms.ROWER_DATA, bytes)
            // gemeten op een echte S4 (ComModule): 1,0 tot 2,0 s tussen berichten, gemiddeld 1,16 s
            sec += if (rnd.nextDouble() < 0.75) 1.02 + rnd.nextDouble() * 0.05 else 1.3 + rnd.nextDouble() * 0.7
        }
        out.sortBy { it.atNanos }
        return out
    }
}
