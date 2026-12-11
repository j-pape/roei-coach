// Crew tracking (phase 5a): rules for tracking several rowers in one boat. Pure Kotlin; the MediaPipe link is in :app (CrewAnalyzer).
// Design (docs/analyse-algoritmes.md chapter 18): a separate tracking frame per seat; identity gate 1.1 T (seat spacing is 2.5-3 T);
// rigid crew model (each seat keeps a fixed position along the boat axis relative to the shared boat reference); the order along the axis stays the same.
package nl.roeicoach.core

import kotlin.math.abs
import kotlin.math.hypot

object CrewTrackParams {
    /** Identity and re-detection gate in crew mode (trunk lengths T); in single mode 2.5 T. */
    const val IDENTITY_GATE_T = 1.1
    /**
     * Allowed deviation (T) of the hip from its median place in boat coordinates: beyond that it is another person. The stroke itself is 0.8-1.7 T (BoatParams), the
     * median is not in the middle and the hull tracking is noisy, so 1.7 T; the neighbour sits at 2.5-4 T minus its own stroke (>= 2.2 T).
     */
    const val SLIDE_HALF_T = 1.4
    const val SLIDE_MARGIN_T = 0.3
    /** Two trackers closer than this (T) to each other follow the same person. */
    const val MIN_SEPARATION_T = 1.0
    /** Distance between consecutive seats (T) for the proposal. */
    const val SEAT_SPACING_T = 3.0
    /** A proposal is placed on the nearest detection that lies this many T (min, max) from the previous seat towards the bow (J06 measures 3.3-4.1 T). */
    const val PROPOSE_MIN_T = 2.0
    const val PROPOSE_MAX_T = 5.0
}

/**
 * Rigid crew model of one seat: the hip in boat coordinates (image minus boat displacement, x in pixels) moves within the stroke around a fixed place.
 * `anchor` is the running median of the seen hip position; until there are [MIN_SAMPLES] the seat is not yet constrained (fixed at seeding).
 */
class SeatRange(seedBoatX: Double) {
    private val xs = ArrayList<Double>().also { it.add(seedBoatX) }
    var anchor = seedBoatX; private set

    fun inRange(hipBoatX: Double, torsoPx: Double): Boolean = abs(hipBoatX - anchor) <= (CrewTrackParams.SLIDE_HALF_T + CrewTrackParams.SLIDE_MARGIN_T) * torsoPx

    /** Records an accepted measurement (the median over the last 150 measurements follows slow drift of the boat reference). */
    fun add(hipBoatX: Double) {
        xs.add(hipBoatX)
        if (xs.size > 150) xs.removeAt(0)
        anchor = xs.sorted()[xs.size shr 1]
    }
}

/**
 * Two or more trackers that end up on the same person (distance < MIN_SEPARATION_T x trunk length): the tracker that fits its prediction
 * worse (larger distance to the predicted position) is declared lost. `centres`/`predicted` in pixels, null = no detection. Returns per seat
 * true if that seat must be declared lost. The order along the axis must also stay the same: if a seat crosses the order, the same applies
 * (the worst-fitting of the crossing pair).
 */
fun resolveSeatConflicts(centres: List<Pt?>, predicted: List<Pt?>, torsoPx: List<Double>, direction: Int): BooleanArray {
    val n = centres.size
    val lost = BooleanArray(n)
    fun fit(i: Int): Double = if (centres[i] != null && predicted[i] != null) hypot(centres[i]!!.x - predicted[i]!!.x, centres[i]!!.y - predicted[i]!!.y) else Double.MAX_VALUE / 2
    for (i in 0 until n) for (j in i + 1 until n) {
        val a = centres[i] ?: continue
        val b = centres[j] ?: continue
        if (lost[i] || lost[j]) continue
        val t = minOf(torsoPx[i], torsoPx[j])
        val converged = hypot(a.x - b.x, a.y - b.y) < CrewTrackParams.MIN_SEPARATION_T * t
        // seat i is closer to the stroke (lower index) than j: along the boat axis (direction = towards the feet = towards the stern) x_i should lie "further towards the feet"
        val crossed = direction * (a.x - b.x) < 0
        if (converged || crossed) { if (fit(i) <= fit(j)) lost[j] = true else lost[i] = true }
    }
    return lost
}

/** A proposed seat: the expected centre (normalised) and whether a detection lies on it (`found`). */
class SeatProposal(val seat: Int, val x: Double, val y: Double, val found: Boolean)

/**
 * Proposes the remaining seats from a wide detection on the first image: from the stroke seat (seat 0) every 3 T towards the bow (opposite to the
 * direction of the feet: the rowers sit facing the stern). Each step takes the nearest detection 2-5 T towards the bow, otherwise the expected place stays (`found` false). Never pick the stroke seat itself: the stroke seat is always the tapped person.
 */
fun proposeSeats(detections: List<Pose>, strokeX: Double, strokeY: Double, strokeTorsoPx: Double, direction: Int, width: Double, height: Double, seats: Int): List<SeatProposal> {
    val out = ArrayList<SeatProposal>()
    out.add(SeatProposal(0, strokeX, strokeY, true))
    val cs = detections.mapNotNull { p -> torsoMeasure(p, 0.4, width, height)?.let { Pt(it.x, it.y) } }
    var prevX = strokeX
    var prevY = strokeY
    for (k in 1 until seats) {
        val ex = prevX - direction * CrewTrackParams.SEAT_SPACING_T * strokeTorsoPx / width
        val ey = prevY
        var best: Pt? = null
        var bd = Double.MAX_VALUE
        for (c in cs) {
            val dx = direction * (prevX - c.x) * width // positive = towards the bow
            val d = hypot((c.x - prevX) * width, (c.y - prevY) * height)
            if (dx > 0 && d >= CrewTrackParams.PROPOSE_MIN_T * strokeTorsoPx && d <= CrewTrackParams.PROPOSE_MAX_T * strokeTorsoPx && d < bd) { bd = d; best = c }
        }
        out.add(SeatProposal(k, best?.x ?: ex, best?.y ?: ey, best != null))
        prevX = best?.x ?: ex
        prevY = best?.y ?: ey
    }
    return out
}
