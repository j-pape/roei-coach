// Correspondeert met lab/src/analysis/estimate.ts
// Patroon "meerdere schatters + fusie": elke meting kan uit meerdere technieken komen, elk met een vertrouwen; een kleine
// fusiestap kiest of combineert. Registreert welke schatter is gebruikt en het resulterende vertrouwen.
package nl.roeicoach.core

import kotlin.math.hypot

/** Eén schatting: waarde, vertrouwen (0..1) en de bron (naam van de schatter). */
data class Estimate<T>(val value: T, val confidence: Double, val source: String)

/** Kandidaat van één schatter; value = null als die schatter niets kan zeggen. Volgorde in de lijst = prioriteit (beste eerst). */
class Candidate<T>(val value: T?, val confidence: Double, val source: String)

class WeightedValue<T>(val value: T, val weight: Double)

class FuseOptions<T>(
    /** Zijn twee waarden het eens? */
    val agree: (T, T) -> Boolean,
    /** Vertrouwensgewogen combinatie van de eens zijnde waarden. */
    val blend: (List<WeightedValue<T>>) -> T,
    /** Kandidaten met minder vertrouwen tellen niet mee. */
    val minConfidence: Double? = null,
    /** Factor (0..1) waarmee het vertrouwen daalt als een kandidaat met aanzienlijk vertrouwen het oneens is. */
    val disagreementPenalty: Double? = null,
    /** Bij onenigheid: kies welke kandidaat wint (standaard de eerste, dus de hoogste prioriteit). */
    val onDisagree: ((Candidate<T>, List<Candidate<T>>) -> Candidate<T>)? = null,
)

/**
 * Fusie: de eerste bruikbare kandidaat is de primaire. Kandidaten die het ermee eens zijn worden vertrouwensgewogen meegenomen
 * (hogere zekerheid dan elk afzonderlijk, begrensd op 1); is er een kandidaat oneens, dan daalt het vertrouwen met `disagreementPenalty`
 * en kan `onDisagree` een andere winnaar kiezen. De bron noemt alle gebruikte schatters ("a+b") en "(oneens: c)" bij onenigheid.
 */
fun <T> fuse(cands: List<Candidate<T>>, o: FuseOptions<T>): Estimate<T>? {
    val minC = o.minConfidence ?: 0.0
    val usable = cands.filter { it.value != null && it.confidence >= minC && it.confidence > 0 }
    if (usable.isEmpty()) return null
    var primary = usable[0]
    val rest = usable.drop(1)
    @Suppress("UNCHECKED_CAST")
    fun v(c: Candidate<T>): T = c.value as T
    var agreeing = listOf(primary) + rest.filter { o.agree(v(primary), v(it)) }
    var disagreeing = rest.filter { !o.agree(v(primary), v(it)) }
    var penalised = false
    if (disagreeing.isNotEmpty()) {
        penalised = true
        val onDis = o.onDisagree
        if (onDis != null) {
            val winner = onDis(primary, disagreeing)
            if (winner !== primary) {
                val all = usable
                primary = winner
                agreeing = listOf(primary) + all.filter { it !== primary && o.agree(v(primary), v(it)) }
                disagreeing = all.filter { it !== primary && !o.agree(v(primary), v(it)) }
            }
        }
    }
    val items = agreeing.map { WeightedValue(v(it), it.confidence) }
    val value = if (items.size == 1) items[0].value else o.blend(items)
    // gecombineerd vertrouwen: 1 - product(1 - c): meerdere onafhankelijke, eensgezinde schatters verhogen de zekerheid
    var conf = 1 - agreeing.fold(1.0) { a, c -> a * (1 - c.confidence) }
    if (penalised) conf *= 1 - (o.disagreementPenalty ?: 0.5)
    val source = agreeing.joinToString("+") { it.source } + (if (disagreeing.isNotEmpty()) " (oneens: ${disagreeing.joinToString(",") { it.source }})" else "")
    return Estimate(value, maxOf(0.0, minOf(1.0, conf)), source)
}

/** Fusie-instellingen voor punten (x,y): akkoord binnen `tol` en gewogen gemiddelde. */
fun pointFuse(tol: Double, disagreementPenalty: Double? = null, onDisagree: ((Candidate<Pt>, List<Candidate<Pt>>) -> Candidate<Pt>)? = null): FuseOptions<Pt> =
    FuseOptions(
        agree = { a, b -> hypot(a.x - b.x, a.y - b.y) <= tol },
        blend = { items ->
            val w = items.fold(0.0) { a, i -> a + i.weight }
            Pt(items.fold(0.0) { a, i -> a + i.value.x * i.weight } / w, items.fold(0.0) { a, i -> a + i.value.y * i.weight } / w)
        },
        disagreementPenalty = disagreementPenalty,
        onDisagree = onDisagree,
    )
