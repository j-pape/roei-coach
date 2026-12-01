// Ploeg-volgen (fase 5a): regels voor het volgen van meerdere roeiers in één boot. Pure Kotlin; de MediaPipe-koppeling staat in :app (CrewAnalyzer).
// Ontwerp (docs/analyse-algoritmes.md hoofdstuk 18): een eigen volgkader per plaats; identiteitspoort 1,1 T (plaatsafstand is 2,5-3 T);
// stijf ploegmodel (elke plaats houdt een vaste positie langs de bootas t.o.v. de gedeelde bootreferentie); de volgorde langs de as blijft gelijk.
package nl.roeicoach.core

import kotlin.math.abs
import kotlin.math.hypot

object CrewTrackParams {
    /** Identiteits- en herdetectiepoort in ploegstand (romplengtes T); in de enkelvoudige stand 2,5 T. */
    const val IDENTITY_GATE_T = 1.1
    /**
     * Toegestane afwijking (T) van de heup t.o.v. zijn mediane plek in bootcoördinaten: daarbuiten is het een andere persoon. De slag zelf is 0,8-1,7 T (BoatParams), de
     * mediaan ligt niet in het midden en het romp-volgen ruist, dus 1,7 T; de buurman zit op 2,5-4 T min zijn eigen slag (>= 2,2 T).
     */
    const val SLIDE_HALF_T = 1.4
    const val SLIDE_MARGIN_T = 0.3
    /** Twee volgers dichter dan dit (T) bij elkaar volgen dezelfde persoon. */
    const val MIN_SEPARATION_T = 1.0
    /** Afstand tussen opeenvolgende plaatsen (T) voor het voorstel. */
    const val SEAT_SPACING_T = 3.0
    /** Een voorstel wordt op de dichtstbijzijnde detectie gezet die zoveel T (min, max) van de vorige plaats naar de boeg ligt (J06 meet 3,3-4,1 T). */
    const val PROPOSE_MIN_T = 2.0
    const val PROPOSE_MAX_T = 5.0
}

/**
 * Stijf ploegmodel van één plaats: de heup in bootcoördinaten (beeld minus bootverplaatsing, x in pixels) beweegt binnen de slag rond een vaste plek.
 * `anchor` is de lopende mediaan van de gezien heuppositie; tot er [MIN_SAMPLES] zijn is de plaats nog niet beperkt (vastgelegd bij het zaaien).
 */
class SeatRange(seedBoatX: Double) {
    private val xs = ArrayList<Double>().also { it.add(seedBoatX) }
    var anchor = seedBoatX; private set

    fun inRange(hipBoatX: Double, torsoPx: Double): Boolean = abs(hipBoatX - anchor) <= (CrewTrackParams.SLIDE_HALF_T + CrewTrackParams.SLIDE_MARGIN_T) * torsoPx

    /** Neemt een geaccepteerde meting op (de mediaan over de laatste 150 metingen volgt langzame drift van de bootreferentie). */
    fun add(hipBoatX: Double) {
        xs.add(hipBoatX)
        if (xs.size > 150) xs.removeAt(0)
        anchor = xs.sorted()[xs.size shr 1]
    }
}

/**
 * Twee of meer volgers die op dezelfde persoon uitkomen (afstand < MIN_SEPARATION_T x romplengte): de volger die slechter bij zijn voorspelling
 * past (grotere afstand tot de voorspelde positie) wordt kwijt verklaard. `centres`/`predicted` in pixels, null = geen detectie. Geeft per plaats
 * true als die plaats kwijt verklaard moet worden. Ook de volgorde langs de as moet gelijk blijven: kruist een plaats de volgorde, dan geldt
 * hetzelfde (de slechtst passende van het kruisende paar).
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
        // plaats i staat dichter bij de slag (lagere index) dan j: langs de bootas (richting = naar de voeten = naar de spiegel) hoort x_i "verder naar de voeten" te liggen
        val crossed = direction * (a.x - b.x) < 0
        if (converged || crossed) { if (fit(i) <= fit(j)) lost[j] = true else lost[i] = true }
    }
    return lost
}

/** Een voorgestelde plaats: het verwachte midden (genormaliseerd) en of er een detectie op ligt (`found`). */
class SeatProposal(val seat: Int, val x: Double, val y: Double, val found: Boolean)

/**
 * Stelt de overige plaatsen voor uit een brede detectie op het eerste beeld: vanaf de slag (plaats 0) om de 3 T richting de boeg (tegengesteld aan de
 * richting van de voeten: de roeiers zitten met het gezicht naar de spiegel). Elke stap pakt de dichtstbijzijnde detectie 2-5 T naar de boeg, anders blijft de verwachte plek staan (`found` false). Nooit de slag zelf kiezen: de slag is altijd de aangetikte persoon.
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
            val dx = direction * (prevX - c.x) * width // positief = naar de boeg
            val d = hypot((c.x - prevX) * width, (c.y - prevY) * height)
            if (dx > 0 && d >= CrewTrackParams.PROPOSE_MIN_T * strokeTorsoPx && d <= CrewTrackParams.PROPOSE_MAX_T * strokeTorsoPx && d < bd) { bd = d; best = c }
        }
        out.add(SeatProposal(k, best?.x ?: ex, best?.y ?: ey, best != null))
        prevX = best?.x ?: ex
        prevY = best?.y ?: ey
    }
    return out
}
