package nl.roeicoach.core

import kotlin.test.assertTrue
import kotlin.test.Test
import kotlin.math.hypot

/**
 * Invariant-check op het daadwerkelijk getekende been (`displayLeg`, dezelfde functie die de overlay voedt) over ALLE frames van de
 * golden clips, zonder hull-volgen (zoals de app: bootreferentie = heupgemiddelde). Controleert heup-voet-afstand, constante dij en scheen,
 * knie omhoog en niet achter de heup, nooit voet = heup of (0,0). Vergelijkt ook met de lab-uitvoer van `legModel` (golden `legsHipMean`).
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
            // zoals de app: geen romp-volgen
            val raw = Golden.rawFrames(doc["input"]).map { RawFrame(it.index, it.timeSec, it.persons, it.rois, null) }
            val frames = smoothFrames(raw, base.smoothing)
            val params = Golden.variant(base, StrokeMethod.Hand, LegModelKind.Detected)
            val d = derive(frames, VideoSize(w, h), params)
            val track = d.tracks[0]
            // cycli zoals in het lab-scenario 'detected' (cyclusmethode), zodat het beenmodel exact met de lab-uitvoer te vergelijken is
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
            // lab-vergelijking: golden legsHipMean (cycli uit de cyclusmethode, dus alleen indicatief bij andere cycli)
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
                "${id.padEnd(4)} frames ${n.toString().padStart(4)} getekend model ${drawn.toString().padStart(4)} terugval gemeten ${fallback.toString().padStart(4)} overtredingen $viol | heup-voet/been min ${formatFixed(if (drawn > 0) minReach else 0.0, 2)} max ${formatFixed(maxReach, 2)} | legModel gelijk aan lab: $modelSame frames; getekende voet gelijk aan lab-model (<0,02 T): $footSame van $footCmp, max verschil ${formatFixed(maxFootDiffT, 2)} T",
            )
        }
        println("\n=== Been-invarianten (getekend been, zonder hull) ===\n" + lines.joinToString("\n") + "\n")
        assertTrue(totalViolations == 0, "overtredingen: $totalViolations\n" + lines.joinToString("\n"))
    }
}
