package nl.roeicoach.core

import kotlin.test.assertTrue
import kotlin.test.Test
import kotlin.math.hypot

/**
 * Invariant check on the leg actually drawn (`displayLeg`, the same function that feeds the overlay) over ALL frames of the
 * golden clips, without hull tracking (like the app: boat reference = hip average). Checks hip-foot distance, constant thigh and shank,
 * knee up and not behind the hip, never foot = hip or (0,0). Also compares with the lab output of `legModel` (golden `legsHipMean`).
 */
class GoldenLegsInvariantTest {
    @Test
    fun drawnLegsAreAlwaysAnatomicallyPossible() {
        val lines = ArrayList<String>()
        var totalViolations = 0
        for (id in Golden.CLIPS) {
            val doc = Golden.load(id)
            val w = doc["video"]["width"].dbl()
            val h = doc["video"]["height"].dbl()
            val base = Golden.params(doc["params"]["base"])
            // like the app: no hull tracking
            val raw = Golden.rawFrames(doc["input"]).map { RawFrame(it.index, it.timeSec, it.persons, it.rois, null) }
            val frames = smoothFrames(raw, base.smoothing)
            val params = Golden.variant(base, StrokeMethod.Hand, LegModelKind.Detected)
            val d = derive(frames, VideoSize(w, h), params)
            val track = d.tracks[0]
            // cycles as in the lab scenario 'detected' (cycle method), so the leg model can be compared exactly with the lab output
            val cycles = doc["expected"]["scenarios"]["detected"]["cycles"].arr().map { Cycle(it["catchSec"].dbl(), it["finishSec"].dbl(), it["nextCatchSec"].dbl()) }
            val model = if (cycles.isNotEmpty()) assessedProfiles(frames, 0, track.side, track.direction, w, h, base.signals.minVisibility, cycles, base.boat).legs
            else legModel(frames, 0, track.side, w, h, base.signals.minVisibility)
            val idx = sideIndices(track.side)
            var n = 0
            var drawn = 0
            var fallback = 0
            var viol = 0
            var minReach = Double.MAX_VALUE
            var maxReach = 0.0
            val T = model.torsoPx
            val leg = ((model.thighT ?: 0.0) + (model.shankT ?: 0.0)) * T
            // lab comparison: golden legsHipMean (cycles from the cycle method, so only indicative with other cycles)
            val lab = doc["expected"]["scenarios"]["detected"]["legsHipMean"]
            val labFoot = lab["foot"].arr()
            var modelSame = 0
            var footSame = 0
            var footCmp = 0
            var maxFootDiffT = 0.0
            frames.forEachIndexed { i, f ->
                val p = f.persons.getOrNull(0)?.smoothed ?: return@forEachIndexed
                val hip = Pt(p[idx.hip].x * w, p[idx.hip].y * h)
                n++
                model.foot[i]?.let { mf -> labFoot[i].ptOrNull()?.let { lf -> if (hypot(lf.x - mf.x, lf.y - mf.y) / T < 1e-3) modelSame++ } }
                val dl = displayLeg(model, i, hip, track.direction, f.timeSec)
                if (dl == null) { fallback++; return@forEachIndexed }
                drawn++
                val v = legViolations(hip, dl, model.thighT!! * T, model.shankT!! * T, track.direction)
                if (v.isNotEmpty()) { viol++; println("  $id frame $i: $v") }
                val r = hypot(dl.foot.x - hip.x, dl.foot.y - hip.y) / leg
                minReach = minOf(minReach, r); maxReach = maxOf(maxReach, r)
                labFoot[i].ptOrNull()?.let { lf ->
                    footCmp++
                    val dd = hypot(lf.x - dl.foot.x, lf.y - dl.foot.y) / T
                    if (dd < 0.02) footSame++
                    maxFootDiffT = maxOf(maxFootDiffT, dd)
                }
            }
            totalViolations += viol
            lines.add(
                "${id.padEnd(4)} frames ${n.toString().padStart(4)} drawn model ${drawn.toString().padStart(4)} fallback measured ${fallback.toString().padStart(4)} violations $viol | hip-foot/leg min ${formatFixed(if (drawn > 0) minReach else 0.0, 2)} max ${formatFixed(maxReach, 2)} | legModel equal to lab: $modelSame frames; drawn foot equal to lab model (<0.02 T): $footSame of $footCmp, max difference ${formatFixed(maxFootDiffT, 2)} T",
            )
        }
        println("\n=== Leg invariants (drawn leg, without hull) ===\n" + lines.joinToString("\n") + "\n")
        assertTrue(totalViolations == 0, "violations: $totalViolations\n" + lines.joinToString("\n"))
    }
}
