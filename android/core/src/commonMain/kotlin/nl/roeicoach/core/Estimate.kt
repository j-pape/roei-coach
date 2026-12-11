// Corresponds to lab/src/analysis/estimate.ts
// Pattern "multiple estimators + fusion": each measurement can come from several techniques, each with a confidence; a small
// fusion step chooses or combines. Records which estimator was used and the resulting confidence.
package nl.roeicoach.core

import kotlin.math.hypot

/** One estimate: value, confidence (0..1) and the source (name of the estimator). */
data class Estimate<T>(val value: T, val confidence: Double, val source: String)

/** Candidate from one estimator; value = null if that estimator cannot say anything. Order in the list = priority (best first). */
class Candidate<T>(val value: T?, val confidence: Double, val source: String)

class WeightedValue<T>(val value: T, val weight: Double)

class FuseOptions<T>(
    /** Do two values agree? */
    val agree: (T, T) -> Boolean,
    /** Confidence-weighted combination of the agreeing values. */
    val blend: (List<WeightedValue<T>>) -> T,
    /** Candidates with less confidence do not count. */
    val minConfidence: Double? = null,
    /** Factor (0..1) by which the confidence drops if a candidate with considerable confidence disagrees. */
    val disagreementPenalty: Double? = null,
    /** On disagreement: choose which candidate wins (by default the first, so the highest priority). */
    val onDisagree: ((Candidate<T>, List<Candidate<T>>) -> Candidate<T>)? = null,
)

/**
 * Fusion: the first usable candidate is the primary one. Candidates that agree with it are included confidence-weighted
 * (higher certainty than each separately, capped at 1); if a candidate disagrees, the confidence drops by `disagreementPenalty`
 * and `onDisagree` can choose a different winner. The source lists all estimators used ("a+b") and "(oneens: c)" (Dutch for "disagrees", kept as the literal output) on disagreement.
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
    // combined confidence: 1 - product(1 - c): several independent, agreeing estimators raise the certainty
    var conf = 1 - agreeing.fold(1.0) { a, c -> a * (1 - c.confidence) }
    if (penalised) conf *= 1 - (o.disagreementPenalty ?: 0.5)
    val source = agreeing.joinToString("+") { it.source } + (if (disagreeing.isNotEmpty()) " (oneens: ${disagreeing.joinToString(",") { it.source }})" else "")
    return Estimate(value, maxOf(0.0, minOf(1.0, conf)), source)
}

/** Fusion options for points (x,y): agreement within `tol` and weighted mean. */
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
