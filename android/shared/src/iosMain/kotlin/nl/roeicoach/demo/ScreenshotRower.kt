package nl.roeicoach.demo

import nl.roeicoach.core.Landmark
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Synthetic rower for the App Store screenshots (iOS only, debug launch arguments only; see `ScreenshotData`): a side view built from joint angles with constant segment lengths and the
 * usual stroke timing (drive about 40% of the cycle: legs first, then trunk, then arms; recovery in the reverse order). Used for the generated landmarks and, in the CI, for
 * the cartoon video behind the skeleton (`iosApp/scripts/render-demo-rower.py` draws the same geometry, keep them in step). No photo and no real person anywhere.
 * Coordinates are normalised on a 1280 x 720 picture. The rower faces to the right, the feet stand at the right (like [DemoData]).
 */
object ScreenshotRower {
    const val W = 1280.0
    const val H = 720.0
    private const val ANKLE_X = 1010.0
    private const val ANKLE_Y = 470.0
    private const val SEAT_Y = 395.0 // hip height
    private const val THIGH = 165.0
    private const val SHIN = 150.0
    private const val TORSO = 160.0
    private const val ARM = 175.0
    const val DRIVE_FRACTION = 0.40

    private fun smooth(x: Double): Double { val c = x.coerceIn(0.0, 1.0); return c * c * (3 - 2 * c) }

    /** Starts fast (the leg drive pushes off the stretcher at once) and rounds off at the end. */
    private fun easeOut(x: Double): Double = sin(PI / 2 * x.coerceIn(0.0, 1.0))

    /** Progress of legs, trunk and arms in 0..1 (0 = catch position, 1 = finish position) at cycle fraction `u` (0 = catch). */
    fun progress(u: Double): Triple<Double, Double, Double> {
        val f = u - floor(u)
        return if (f < DRIVE_FRACTION) {
            val d = f / DRIVE_FRACTION
            Triple(easeOut(d / 0.62), smooth((d - 0.1) / 0.8), smooth((d - 0.45) / 0.55))
        } else {
            val r = (f - DRIVE_FRACTION) / (1 - DRIVE_FRACTION)
            Triple(1 - ((r - 0.35) / 0.65).coerceIn(0.0, 1.0).pow(1.6), 1 - ((r - 0.1) / 0.9).coerceIn(0.0, 1.0).pow(1.6), 1 - smooth(r / 0.32))
        }
    }

    class Joints(val hip: Pair<Double, Double>, val knee: Pair<Double, Double>, val ankle: Pair<Double, Double>, val shoulder: Pair<Double, Double>, val elbow: Pair<Double, Double>, val hand: Pair<Double, Double>, val head: Pair<Double, Double>)

    /** The cycle fraction at time `t` (s): `spm` strokes per minute with a slow drift of the rate (about +-1.7 spm), so the charts of a session are not perfectly flat. `lagSec` shifts a second rower. The CI video script uses the same formula. */
    fun phase(t: Double, spm: Double, lagSec: Double = 0.0): Double { val x = t - lagSec; return x * spm / 60.0 + 0.04 * sin(2 * PI * x / 11.0) }

    fun joints(u: Double, dx: Double = 0.0): Joints {
        val (legs, trunk, arms) = progress(u)
        val ax = ANKLE_X + dx
        val ankle = ax to ANKLE_Y
        val dist = 105.0 + (300.0 - 105.0) * legs // horizontal hip-ankle distance: compressed at the catch, nearly straight at the finish
        val hip = (ax - dist) to SEAT_Y
        val dx = ankle.first - hip.first
        val dy = ankle.second - hip.second
        val d = sqrt(dx * dx + dy * dy).coerceAtMost(THIGH + SHIN - 1.0)
        // knee: intersection of the circles around hip (thigh) and ankle (shin), the upper one
        val a = (THIGH * THIGH - SHIN * SHIN + d * d) / (2 * d)
        val h = sqrt((THIGH * THIGH - a * a).coerceAtLeast(0.0))
        val mx = hip.first + a * dx / d
        val my = hip.second + a * dy / d
        val knee = (mx + h * dy / d) to (my - h * dx / d)
        val lean = (25.0 - 55.0 * trunk) * PI / 180.0 // positive = leaning to the feet (forward)
        val shoulder = (hip.first + TORSO * sin(lean)) to (hip.second - TORSO * cos(lean))
        val handCatch = (shoulder.first + ARM * 0.97) to (shoulder.second + 28.0)
        val handFinish = (shoulder.first + 38.0) to (shoulder.second + 62.0)
        val hand = (handCatch.first + (handFinish.first - handCatch.first) * arms) to (handCatch.second + (handFinish.second - handCatch.second) * arms)
        val elbow = ((shoulder.first + hand.first) / 2 - 6 * arms) to ((shoulder.second + hand.second) / 2 + 34.0 * arms + 6.0)
        val head = (shoulder.first + 22 * sin(lean) + 6) to (shoulder.second - 52.0)
        return Joints(hip, knee, ankle, shoulder, elbow, hand, head)
    }

    private fun n(p: Pair<Double, Double>) = p.first / W to p.second / H

    /** 33 landmarks (MediaPipe order, both body sides identical) for the cycle fraction `u`. */
    fun pose(u: Double, dx: Double = 0.0): List<Landmark> {
        val j = joints(u, dx)
        val pts = Array(33) { Landmark(0.5, 0.5, 0.0, 0.9) }
        fun set(i: Int, p: Pair<Double, Double>) { val (x, y) = n(p); pts[i] = Landmark(x, y, 0.0, 0.95) }
        set(0, j.head)
        for (i in intArrayOf(11, 12)) set(i, j.shoulder)
        for (i in intArrayOf(13, 14)) set(i, j.elbow)
        for (i in intArrayOf(15, 16)) set(i, j.hand)
        for (i in intArrayOf(23, 24)) set(i, j.hip)
        for (i in intArrayOf(25, 26)) set(i, j.knee)
        for (i in intArrayOf(27, 28)) set(i, j.ankle)
        for (i in intArrayOf(29, 30)) set(i, j.ankle.first - 14 to j.ankle.second + 12)
        for (i in intArrayOf(31, 32)) set(i, j.ankle.first + 34 to j.ankle.second + 6)
        return pts.toList()
    }
}
