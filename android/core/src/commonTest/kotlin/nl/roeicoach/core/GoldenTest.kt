package nl.roeicoach.core

import kotlinx.serialization.json.JsonElement
import kotlin.test.assertEquals
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Compares the Kotlin core with the golden data from the lab (lab/eval/golden.mjs, format: docs/golden-data.md).
 * Per clip the same input (raw landmarks + hull-tracking result) through the same pipeline; output compared per component.
 */
class GoldenTest {
    private class Ctx(val id: String) {
        val doc: JsonElement = Golden.load(id)
        val exp = doc["expected"]
        val width = doc["video"]["width"].dbl()
        val height = doc["video"]["height"].dbl()
        val fps = doc["video"]["fps"].dbl()
        val size = VideoSize(width, height)
        val base = Golden.params(doc["params"]["base"])
        val mv = base.signals.minVisibility
        val raw = Golden.rawFrames(doc["input"])
        val frames = smoothFrames(raw, base.smoothing)
        val derivedHand = derive(frames, size, Golden.variant(base, StrokeMethod.Hand, LegModelKind.Detected))
        val derivedCycle = derive(frames, size, Golden.variant(base, StrokeMethod.Cycle, LegModelKind.Detected))
        val derivedCycleIk = derive(frames, size, Golden.variant(base, StrokeMethod.Cycle, LegModelKind.Constrained))
        val track get() = derivedHand.tracks[0]
        val report = GoldenReport(id)
    }

    private fun sideOf(c: Ctx) = c.track.side

    // One test per clip (previously a dynamic container per clip with a test per step). Each step runs separately; a failed step
    // does not stop the next one, and at the end the test reports all failed steps with clip, step and field.
    @Test fun goldenJ03() = golden("J03")
    @Test fun goldenJ06() = golden("J06")
    @Test fun goldenJ07() = golden("J07")
    @Test fun golden31() = golden("31")

    private fun golden(id: String) {
        val c = Ctx(id)
        val steps = listOf<Pair<String, (Ctx) -> Unit>>(
            "smoothing (One Euro)" to ::smoothing,
            "side, direction, signals" to ::tracksAndSignals,
            "wrist gate and wrist track" to ::wrist,
            "cycle signal and periods" to ::cycleSignal,
            "catch/finish/SPM (hand, cycle, cycle-ik)" to ::strokes,
            "boat frame and hip mean" to ::boatFrames,
            "scenario detected" to { x -> scenario(x, "detected") },
            "scenario coach" to { x -> scenario(x, "coach") },
            "follow camera (ROI)" to ::roi,
        )
        val problems = ArrayList<String>()
        for ((name, fn) in steps) {
            try { fn(c) } catch (e: Throwable) { problems.add("clip $id, step '$name': ${e::class.simpleName}: ${e.message}") }
        }
        println("\n=== Golden clip $id ===\n" + c.report.text() + "\n")
        val fails = c.report.failures("")
        if (fails.isNotEmpty()) problems.add("deviations from golden clip $id:\n" + fails.joinToString("\n"))
        assertTrue(problems.isEmpty(), problems.joinToString("\n"))
    }

    private fun finish(c: Ctx, prefix: String) {
        val f = c.report.failures(prefix)
        assertTrue(f.isEmpty(), f.joinToString("\n"))
    }

    // ---- 1. smoothing ----
    private fun smoothing(c: Ctx) {
        val q = c.report.q("smoothing.landmark", "1e-6 abs")
        val sm = c.exp["smoothed"]
        val step = sm["step"].int()
        for (fr in sm["frames"].arr()) {
            val i = fr["i"].int()
            val idx = c.frames.indexOfFirst { it.index == i }
            val persons = fr["persons"].arr()
            assertEquals(persons.size, c.frames[idx].persons.size, "number of persons frame $i")
            persons.forEachIndexed { k, p ->
                val a = p.arr()
                val pose = c.frames[idx].persons[k].smoothed
                for (l in 0 until a.size / 2) {
                    c.report.num(q, "frame $i p$k lm$l x", pose[l].x, a[2 * l].dbl(), 1e-6)
                    c.report.num(q, "frame $i p$k lm$l y", pose[l].y, a[2 * l + 1].dbl(), 1e-6)
                }
            }
        }
        assertTrue(step > 0)
        finish(c, "smoothing")
    }

    // ---- 2. side, direction, signals ----
    private fun tracksAndSignals(c: Ctx) {
        val r = c.report
        val tracks = c.exp["tracks"].arr()
        assertEquals(tracks.size, c.derivedHand.tracks.size, "number of tracks")
        val qScore = r.q("track.sideScores", "1e-9")
        val qSide = r.q("track.side/direction", "exact")
        val qConf = r.q("track.directionConfidence", "1e-9")
        val qSig = r.q("signals.angles+hand", "1e-6 abs+rel")
        tracks.forEachIndexed { k, t ->
            val a = c.derivedHand.tracks[k]
            r.exact(qSide, "t$k side", a.side.id, t["side"].str())
            r.exact(qSide, "t$k direction", a.direction, t["direction"].int())
            r.num(qScore, "t$k left", a.sideScores.left, t["sideScores"]["left"].dbl(), 1e-9)
            r.num(qScore, "t$k right", a.sideScores.right, t["sideScores"]["right"].dbl(), 1e-9)
            r.num(qConf, "t$k", a.directionConfidence, t["directionConfidence"].dbl(), 1e-9)
            val sg = t["signals"]
            fun cmp(name: String, mine: List<Double?>) {
                val e = sg[name].arr()
                assertEquals(e.size, mine.size, "length $name")
                for (i in mine.indices) r.num(qSig, "t$k $name[$i]", mine[i], e[i].dblOrNull(), 1e-6, 1e-6)
            }
            cmp("kneeAngleDeg", a.signals.kneeAngleDeg)
            cmp("hipAngleDeg", a.signals.hipAngleDeg)
            cmp("trunkInclinationDeg", a.signals.trunkInclinationDeg)
            cmp("elbowAngleDeg", a.signals.elbowAngleDeg)
            cmp("handPosition", a.signals.handPosition)
        }
        finish(c, "track.")
        finish(c, "signals")
    }

    // ---- 3. wrist ----
    private fun wrist(c: Ctx) {
        val r = c.report
        val side = sideOf(c)
        val w = c.exp["wrist"]
        val plaus = wristPlausible(c.frames, 0, side, c.width, c.height, c.mv)
        val tr = wristTrack(c.frames, 0, side, c.width, c.height, c.mv, DEFAULT_WRIST_GATE.copy(forearmCheck = true))
        val qp = r.q("wrist.plausible", "exact")
        val qpos = r.q("wrist.pos", "1e-6 abs+rel")
        val qsrc = r.q("wrist.source", "exact")
        val ep = w["plausible"].arr()
        val epos = w["pos"].arr()
        val esrc = w["source"].arr()
        for (i in plaus.indices) {
            r.exact(qp, "plausible[$i]", plaus[i], ep[i].int() == 1)
            val e = epos[i].ptOrNull()
            r.num(qpos, "pos[$i].x", tr.pos[i]?.x, e?.x, 1e-6, 1e-6)
            r.num(qpos, "pos[$i].y", tr.pos[i]?.y, e?.y, 1e-6, 1e-6)
            r.exact(qsrc, "source[$i]", tr.source[i]?.id, esrc[i].strOrNull())
        }
        finish(c, "wrist")
    }

    // ---- 4. cycle signal and period estimation ----
    private fun cycleSignal(c: Ctx) {
        val r = c.report
        val side = sideOf(c)
        val cp = c.base.strokes.cycle
        val ci = cycleInputs(
            c.frames, 0, side, c.track.direction, c.width, c.height, c.mv,
            DEFAULT_WRIST_GATE.copy(wristJumpTorsos = cp.wristJumpTorsos, wristJumpNeighbours = 2, wristBelowKneeTorsos = cp.wristBelowKneeTorsos), null,
        )
        val e = c.exp["cycle"]
        val qi = r.q("cycle.inputs", "1e-6 abs+rel")
        fun cmp(name: String, mine: List<Double?>) {
            val a = e["inputs"][name].arr()
            for (i in mine.indices) r.num(qi, "$name[$i]", mine[i], a[i].dblOrNull(), 1e-6, 1e-6)
        }
        cmp("knee", ci.knee); cmp("hip", ci.hip); cmp("elbow", ci.elbow); cmp("wristShoulder", ci.wristShoulder); cmp("ankleVis", ci.ankleVis)
        val fused = fuseCycle(ci, cp, c.mv)
        val qf = r.q("cycle.fused", "1e-6 abs+rel")
        val ef = e["fused"].arr()
        for (i in fused.indices) r.num(qf, "fused[$i]", fused[i], ef[i].dblOrNull(), 1e-6, 1e-6)
        val samples = ArrayList<Sample>()
        for (i in ci.times.indices) fused[i]?.let { samples.add(Sample(ci.times[i], it)) }
        val per = estimatePeriods(samples, cp)
        val ep = e["periods"].arr()
        assertEquals(ep.size, per.size, "number of period estimates")
        val qp = r.q("cycle.periods", "1e-6 abs+rel")
        per.forEachIndexed { i, p ->
            r.num(qp, "period[$i].time", p.timeSec, ep[i]["timeSec"].dbl(), 1e-6, 1e-6)
            r.num(qp, "period[$i].period", p.periodSec, ep[i]["periodSec"].dbl(), 1e-6, 1e-6)
            r.num(qp, "period[$i].autocorr", p.autocorr, ep[i]["autocorr"].dbl(), 1e-6, 1e-6)
        }
        finish(c, "cycle.")
    }

    // ---- 5. catch / finish / SPM ----
    private fun compareStrokes(c: Ctx, label: String, mine: StrokeResult, exp: JsonElement) {
        val r = c.report
        val ec = exp["catches"].arr()
        val ef = exp["finishes"].arr()
        val es = exp["strokes"].arr()
        val qn = r.q("strokes.$label.count", "exact")
        r.exact(qn, "catches", mine.catches.size, ec.size)
        r.exact(qn, "finishes", mine.finishes.size, ef.size)
        r.exact(qn, "strokes", mine.strokes.size, es.size)
        if (mine.catches.size != ec.size || mine.finishes.size != ef.size || mine.strokes.size != es.size) return
        val qt = r.q("strokes.$label.catch/finish time (s)", "1e-6 s")
        val qv = r.q("strokes.$label.event value", "1e-6 abs+rel")
        mine.catches.forEachIndexed { i, e ->
            r.num(qt, "catch[$i]", e.timeSec, ec[i]["t"].dbl(), 1e-6)
            r.num(qv, "catch[$i].v", e.value.takeUnless { it.isNaN() }, ec[i]["v"].dblOrNull(), 1e-6, 1e-6)
        }
        mine.finishes.forEachIndexed { i, e ->
            r.num(qt, "finish[$i]", e.timeSec, ef[i]["t"].dbl(), 1e-6)
            r.num(qv, "finish[$i].v", e.value.takeUnless { it.isNaN() }, ef[i]["v"].dblOrNull(), 1e-6, 1e-6)
        }
        val qs = r.q("strokes.$label.SPM", "0.05")
        val qd = r.q("strokes.$label.duration/rolling", "1e-6 abs+rel")
        mine.strokes.forEachIndexed { i, s ->
            val e = es[i]
            r.num(qs, "spm[$i]", s.spm, e["spm"].dbl(), 0.05)
            r.num(qs, "rollingSpm[$i]", s.rollingSpm, e["rollingSpm"].dbl(), 0.05)
            r.num(qs, "spmRobust[$i]", s.spmRobust, e["spmRobust"].dbl(), 0.05)
            r.num(qs, "rollingSpmRobust[$i]", s.rollingSpmRobust, e["rollingSpmRobust"].dbl(), 0.05)
            r.exact(r.q("strokes.$label.tempoEstimated", "exact"), "tempoEstimated[$i]", s.tempoEstimated, e["tempoEstimated"].bool())
            r.num(qd, "dur[$i]", s.durationSec, e["durationSec"].dbl(), 1e-6, 1e-6)
            r.num(qd, "drive[$i]", s.driveDurationSec, e["driveDurationSec"].dbl(), 1e-6, 1e-6)
            r.num(qd, "recovery[$i]", s.recoveryDurationSec, e["recoveryDurationSec"].dbl(), 1e-6, 1e-6)
            r.exact(r.q("strokes.$label.index", "exact"), "index[$i]", s.index, e["index"].int())
        }
    }

    private fun strokes(c: Ctx) {
        val s = c.exp["strokes"]
        compareStrokes(c, "hand", c.derivedHand.strokes, s["hand"])
        compareStrokes(c, "cycle", c.derivedCycle.strokes, s["cycle"])
        compareStrokes(c, "cycleIk", c.derivedCycleIk.strokes, s["cycleIk"])
        finish(c, "strokes.")
    }

    // ---- 6. boat frame and hip mean ----
    private fun compareBoat(c: Ctx, label: String, b: BoatFrame, e: JsonElement) {
        val r = c.report
        r.exact(r.q("boat.$label.source", "exact"), "source", b.source.id, e["source"].str())
        val eo = e["offset"].arr()
        val qo = r.q("boat.$label.offset (px)", "1e-6 abs+rel")
        val qc = r.q("boat.$label.confidence/source", "1e-9 / exact")
        val ec = e["estConfidence"].arr()
        val es = e["estSource"].arr()
        for (i in b.offset.indices) {
            val p = eo[i].ptOrNull()
            r.num(qo, "offset[$i].x", b.offset[i].x, p?.x, 1e-6, 1e-6)
            r.num(qo, "offset[$i].y", b.offset[i].y, p?.y, 1e-6, 1e-6)
            r.num(qc, "conf[$i]", b.estimate[i].confidence, ec[i].dbl(), 1e-9)
            r.exact(qc, "src[$i]", b.estimate[i].source, es[i].str())
        }
        e.opt("coverage")?.let { r.num(r.q("boat.$label.coverage", "1e-9"), "coverage", b.coverage, it.dbl(), 1e-9) }
        e.opt("measured")?.let { m -> for (i in b.measured.indices) r.exact(r.q("boat.$label.measured", "exact"), "measured[$i]", b.measured[i], m.arr()[i].int() == 1) }
    }

    private fun boatFrames(c: Ctx) {
        val r = c.report
        val side = sideOf(c)
        val hm = c.exp["hipMean"]
        val ref = hipMeanReference(c.frames, 0, side, c.width, c.height, 2.4)
        val qr = r.q("hipMean.reference (px)", "1e-6 abs+rel")
        val er = hm["reference"].arr()
        for (i in ref.indices) {
            val e = er[i].ptOrNull()
            r.num(qr, "ref[$i].x", ref[i]?.x, e?.x, 1e-6, 1e-6)
            r.num(qr, "ref[$i].y", ref[i]?.y, e?.y, 1e-6, 1e-6)
        }
        compareBoat(c, "hipMeanFrame", buildHipMeanBoat(c.frames, 0, side, c.width, c.height), hm["boat"])
        finish(c, "boat.")
        finish(c, "hipMean")
    }

    // ---- 7. scenario: segment series, leg model, profiles, quality ----
    private fun compareSeries(c: Ctx, label: String, s: SegmentSeries, e: JsonElement) {
        val r = c.report
        val q = r.q("$label.velocity (trunk lengths/s)", "1e-4 abs")
        fun cmp(name: String, mine: List<Double?>) {
            val a = e[name].arr()
            for (i in mine.indices) r.num(q, "$name[$i]", mine[i], a[i].dblOrNull(), 1e-4)
        }
        cmp("legs", s.legs); cmp("trunk", s.trunk); cmp("arms", s.arms); cmp("handle", s.handle)
        cmp("reach", s.reach)
        r.num(r.q("$label.torsoPx", "1e-6 abs+rel"), "torsoPx", s.torsoPx, e["torsoPx"].dbl(), 1e-6, 1e-6)
        val qa = r.q("$label.armsDerived", "exact")
        for (i in s.armsDerived.indices) r.exact(qa, "armsDerived[$i]", s.armsDerived[i], e["armsDerived"].arr()[i].int() == 1)
    }

    private fun compareLegs(c: Ctx, label: String, m: LegModel, e: JsonElement) {
        val r = c.report
        val T = m.torsoPx
        val qk = r.q("$label.knee/foot point (trunk lengths)", "1e-3 T")
        val ek = e["knee"].arr()
        val ef = e["foot"].arr()
        val er = e["footRel"].arr()
        val ecf = e["footConfidence"].arr()
        val eref = e["ref"].arr()
        val qm = r.q("$label.ref/confidence", "exact / 1e-9")
        for (i in m.knee.indices) {
            val k = ek[i].ptOrNull()
            val f = ef[i].ptOrNull()
            r.num(qk, "knee[$i].x", m.knee[i]?.x, k?.x, 1e-3, scale = T)
            r.num(qk, "knee[$i].y", m.knee[i]?.y, k?.y, 1e-3, scale = T)
            r.num(qk, "foot[$i].x", m.foot[i]?.x, f?.x, 1e-3, scale = T)
            r.num(qk, "foot[$i].y", m.foot[i]?.y, f?.y, 1e-3, scale = T)
            val rel = er[i].ptOrNull()
            r.num(qk, "footRel[$i].x", m.footRel[i]?.x, rel?.x, 1e-3)
            r.num(qk, "footRel[$i].y", m.footRel[i]?.y, rel?.y, 1e-3)
            r.exact(qm, "ref[$i]", m.ref[i]?.id, eref[i].strOrNull())
            r.num(qm, "footConfidence[$i]", m.footConfidence[i], ecf[i].dbl(), 1e-9)
        }
        val qs = r.q("$label.model", "1e-6 abs+rel")
        r.num(qs, "thighT", m.thighT, e["thighT"].dblOrNull(), 1e-6, 1e-6)
        r.num(qs, "shankT", m.shankT, e["shankT"].dblOrNull(), 1e-6, 1e-6)
        r.num(qs, "torsoPx", m.torsoPx, e["torsoPx"].dbl(), 1e-6, 1e-6)
        r.num(qs, "clampedFraction", m.clampedFraction, e["clampedFraction"].dbl(), 1e-9)
        val an = e["anchor"]
        r.num(qs, "anchor.fromAnkle.x", m.anchorInfo.fromAnkle?.x, an["fromAnkle"].ptOrNull()?.x, 1e-6, 1e-6)
        r.num(qs, "anchor.fromCatch.x", m.anchorInfo.fromCatch?.x, an["fromCatch"].ptOrNull()?.x, 1e-6, 1e-6)
        r.num(qs, "anchor.disagreementT", m.anchorInfo.disagreementT, an["disagreementT"].dblOrNull(), 1e-6, 1e-6)
        r.exact(r.q("$label.anchor.used/source", "exact"), "used", m.anchorInfo.used, an["used"].str())
        r.exact(r.q("$label.anchor.used/source", "exact"), "boatSource", m.anchorInfo.boatSource.id, an["boatSource"].str())
        val est = an["est"]
        r.exact(r.q("$label.anchor.used/source", "exact"), "est null", m.anchorInfo.estimate == null, est is kotlinx.serialization.json.JsonNull)
        if (m.anchorInfo.estimate != null && est !is kotlinx.serialization.json.JsonNull) {
            r.num(qs, "anchor.est.x", m.anchorInfo.estimate!!.value.x, est["value"].ptOrNull()!!.x, 1e-6, 1e-6)
            r.num(qs, "anchor.est.y", m.anchorInfo.estimate!!.value.y, est["value"].ptOrNull()!!.y, 1e-6, 1e-6)
            r.num(qs, "anchor.est.conf", m.anchorInfo.estimate!!.confidence, est["confidence"].dbl(), 1e-9)
            r.exact(r.q("$label.anchor.used/source", "exact"), "est.source", m.anchorInfo.estimate!!.source, est["source"].str())
        }
        val es = e["strokes"].arr()
        val qst = r.q("$label.stroke verdict (ref/uncertain)", "exact")
        r.exact(qst, "count", m.strokes.size, es.size)
        if (m.strokes.size == es.size) m.strokes.forEachIndexed { i, s ->
            val x = es[i]
            r.exact(qst, "stroke[$i].source", s.source.id, x["source"].str())
            r.exact(qst, "stroke[$i].uncertain", s.uncertain, x["uncertain"].bool())
            r.num(qs, "stroke[$i].start", s.startSec, x["startSec"].dbl(), 1e-9)
            r.num(qs, "stroke[$i].end", s.endSec, x["endSec"].dbl(), 1e-9)
            fun chk(name: String, mine: LegRefCheck?, ex: JsonElement) {
                r.exact(qst, "stroke[$i].$name null", mine == null, ex is kotlinx.serialization.json.JsonNull)
                if (mine != null && ex !is kotlinx.serialization.json.JsonNull) {
                    r.num(qs, "stroke[$i].$name.violation", mine.violation, ex["violation"].dbl(), 1e-9)
                    r.num(qs, "stroke[$i].$name.swing", mine.swing, ex["swing"].dbl(), 1e-6, 1e-6)
                    r.exact(qst, "stroke[$i].$name.plausible", mine.plausible, ex["plausible"].bool())
                }
            }
            chk("hull", s.hull, x["hull"])
            chk("tap", s.tap, x["tap"])
            chk("hipMean", s.hipMean, x["hipMean"])
        }
    }

    private fun profileSeries(c: Ctx, label: String, mine: List<Double?>, exp: JsonElement, q: Quantity, where: String) {
        val a = exp.arr()
        assertEquals(a.size, mine.size, "$label length")
        for (i in mine.indices) c.report.num(q, "$where[$i]", mine[i], a[i].dblOrNull(), 1e-4)
    }

    private fun compareProfiles(c: Ctx, label: String, profiles: List<CycleProfile>, e: JsonElement) {
        val r = c.report
        val ep = e["profiles"].arr()
        val qn = r.q("$label.count", "exact")
        r.exact(qn, "profiles", profiles.size, ep.size)
        if (profiles.size != ep.size) return
        val qc = r.q("$label.curves (trunk lengths/s)", "1e-4 abs")
        val qp = r.q("$label.peak times (%)", "1e-6 abs")
        val qq = r.q("$label.quality verdict", "exact")
        val qm = r.q("$label.quality metrics", "1e-6 abs+rel")
        profiles.forEachIndexed { i, p ->
            val x = ep[i]
            r.exact(qq, "p$i.valid", p.valid, x["valid"].bool())
            r.num(qm, "p$i.finishFrac", p.finishFrac, x["finishFrac"].dbl(), 1e-9)
            r.num(qm, "p$i.armsDerivedFraction", p.armsDerivedFraction, x["armsDerivedFraction"].dbl(), 1e-9)
            profileSeries(c, "legs", p.legs, x["legs"], qc, "p$i.legs")
            profileSeries(c, "trunk", p.trunk, x["trunk"], qc, "p$i.trunk")
            profileSeries(c, "arms", p.arms, x["arms"], qc, "p$i.arms")
            profileSeries(c, "rest", p.rest, x["rest"], qc, "p$i.rest")
            r.num(qp, "p$i.legsExtSec", p.legsExtSec, x["legsExtSec"].dblOrNull(), 1e-6)
            r.exact(qq, "p$i.legsExtUncertain", p.legsExtUncertain, x["legsExtUncertain"].bool())
            for (s in SegmentName.entries) {
                r.num(qp, "p$i.driveP.${s.id}", p.peakDrivePct[s], x["peakDrivePct"][s.id].dblOrNull(), 1e-6)
                r.num(qp, "p$i.recoveryP.${s.id}", p.peakRecoveryPct[s], x["peakRecoveryPct"][s.id].dblOrNull(), 1e-6)
            }
            val q = p.quality
            val eq = x["quality"]
            r.exact(qq, "p$i.quality null", q == null, eq is kotlinx.serialization.json.JsonNull)
            if (q != null && eq !is kotlinx.serialization.json.JsonNull) {
                r.exact(qq, "p$i.reliable", q.reliable, eq["reliable"].bool())
                r.exact(qq, "p$i.nearEvents", q.nearEvents, eq["nearEvents"].bool())
                r.exact(qq, "p$i.source", q.source.id, eq["source"].str())
                r.num(qm, "p$i.okFraction", q.okFraction, eq["okFraction"].dbl(), 1e-9)
                r.exact(qq, "p$i.checks", q.checks, eq.opt("checks")?.arr()?.map { it.str() })
                r.exact(qq, "p$i.hullChecks", q.hullChecks, eq.opt("hullChecks")?.arr()?.map { it.str() })
                r.exact(qq, "p$i.legs", q.legs?.let { "${it.source.id}/${it.uncertain}" }, eq.opt("legs")?.let { "${it["source"].str()}/${it["uncertain"].bool()}" })
                val em = eq.opt("metrics")
                r.exact(qq, "p$i.metrics null", q.metrics == null, em == null)
                if (q.metrics != null && em != null) {
                    val m = q.metrics
                    r.num(qm, "p$i.slideT", m.slideT, em["slideT"].dblOrNull(), 1e-6, 1e-6)
                    r.num(qm, "p$i.finishKneeDeg", m.finishKneeDeg, em["finishKneeDeg"].dblOrNull(), 1e-6, 1e-6)
                    r.num(qm, "p$i.catchKneeDeg", m.catchKneeDeg, em["catchKneeDeg"].dblOrNull(), 1e-6, 1e-6)
                    r.num(qm, "p$i.monotonic", m.monotonic, em["monotonic"].dblOrNull(), 1e-6, 1e-6)
                    r.num(qm, "p$i.ankleSpreadT", m.ankleSpreadT, em["ankleSpreadT"].dblOrNull(), 1e-6, 1e-6)
                }
            }
            val sc = sequenceChecks(p)
            val es = e["sequence"].arr()[i]
            r.exact(qq, "p$i.sequence.drive", sc.drive?.id, es["drive"].strOrNull())
            r.exact(qq, "p$i.sequence.recovery", sc.recovery?.id, es["recovery"].strOrNull())
        }
        // average profiles (ghost)
        fun cmpAvg(name: String, avg: CycleAverage?, ex: JsonElement) {
            val q = r.q("$label.average", "1e-4 abs")
            r.exact(r.q("$label.count", "exact"), "$name null", avg == null, ex is kotlinx.serialization.json.JsonNull)
            if (avg == null || ex is kotlinx.serialization.json.JsonNull) return
            profileSeries(c, name, avg.legs, ex["legs"], q, "$name.legs")
            profileSeries(c, name, avg.trunk, ex["trunk"], q, "$name.trunk")
            profileSeries(c, name, avg.arms, ex["arms"], q, "$name.arms")
            r.num(q, "$name.finishFrac", avg.finishFrac, ex["finishFrac"].dbl(), 1e-9)
        }
        cmpAvg("average", if (profiles.isNotEmpty()) averageCycle(profiles, profiles.size - 1, 5) else null, e["average"])
        val upTo = e["averageUpTo"]
        cmpAvg("averageUpTo", if (profiles.isNotEmpty()) averageCycle(profiles, upTo["upTo"].int(), upTo["n"].int()) else null, upTo["value"])
    }

    /** O-diagram at the turning points with the legs from the knee angle and the choice of the best strokes against the lab (v0.4.1). */
    private fun compareOdSummary(c: Ctx, label: String, cycles: List<Cycle>, assessed: AssessedStrokes, e: JsonElement) {
        val r = c.report
        val qe = r.q("$label.O-diagram turning points (valid/choice)", "exact")
        val qo = r.q("$label.O-diagram turning points", "1e-6 abs+rel")
        val qk = r.q("$label.knee legs", "1e-6 abs+rel")
        val od = cycles.mapIndexed { k, cy -> strokeOdiagram(assessed.series[k], cy) }
        val eos = e["strokes"].arr()
        fun cmpCurve(where: String, mine: Curve, ex: JsonElement) {
            r.exact(qe, "$where.len", mine.size, ex.arr().size)
            mine.forEachIndexed { i, v -> r.num(qo, "$where[$i]", v, ex.arr()[i].dblOrNull(), 1e-6, 1e-6) }
        }
        fun cmpOd(where: String, o: ODiagram?, ex: JsonElement) {
            r.exact(qe, "$where null", o == null, ex is kotlinx.serialization.json.JsonNull)
            if (o == null || ex is kotlinx.serialization.json.JsonNull) return
            for ((side2, bp) in listOf("drive" to o.drive, "recovery" to o.recovery)) {
                cmpCurve("$where.$side2.handle", bp.handle, ex[side2]["handle"]); cmpCurve("$where.$side2.legs", bp.legs, ex[side2]["legs"])
                cmpCurve("$where.$side2.trunk", bp.trunk, ex[side2]["trunk"]); cmpCurve("$where.$side2.arms", bp.arms, ex[side2]["arms"])
                cmpCurve("$where.$side2.rest", bp.rest, ex[side2]["rest"])
            }
        }
        od.forEachIndexed { k, o ->
            val x = eos[k]
            r.exact(qe, "od$k.valid", o.result.valid, x["valid"].bool())
            r.exact(qe, "od$k.reason", o.result.reason?.id, x["reason"].strOrNull())
            r.exact(qe, "od$k.turn null", o.turn == null, x["turn"] is kotlinx.serialization.json.JsonNull)
            if (o.turn != null && x["turn"] !is kotlinx.serialization.json.JsonNull) {
                r.num(qo, "od$k.turn.catch", o.turn.catchSec, x["turn"]["catchSec"].dbl(), 1e-6, 1e-6)
                r.num(qo, "od$k.turn.finish", o.turn.finishSec, x["turn"]["finishSec"].dbl(), 1e-6, 1e-6)
                r.num(qo, "od$k.turn.next", o.turn.nextCatchSec, x["turn"]["nextCatchSec"].dbl(), 1e-6, 1e-6)
            }
            r.num(qo, "od$k.drift", o.result.drift, x["drift"].dblOrNull(), 1e-6, 1e-6)
            if (o.result.valid) for (id in KPI_IDS) r.num(qk, "od$k.kpi.$id", o.result.kpis[id], x["kpis"][id].dblOrNull(), 1e-6, 1e-6)
            cmpOd("od$k", o.result.odiagram, x["odiagram"])
        }
        val cands = cycles.indices.map { k ->
            val q = assessed.profiles[k].quality
            val o = od[k]
            StrokeCandidate(
                k, q?.reliable == true && q.source != BoatKind.HipMean && o.result.valid,
                o.result.odiagram?.drive?.handle ?: emptyList(), o.turn?.let { it.finishSec - it.catchSec } ?: 0.0, o.result.kpis["length"] ?: 0.0,
            )
        }
        e["candidates"].arr().forEachIndexed { k, x -> r.exact(qe, "cand$k.eligible", cands[k].eligible, x["eligible"].bool()) }
        fun cmpSel(name: String, sel: StrokeSelection, ex: JsonElement, sum: JsonElement) {
            r.exact(qe, "$name.indices", sel.indices, ex["indices"].arr().map { it.int() })
            r.exact(qe, "$name.auto", sel.auto, ex["auto"].bool())
            r.exact(qe, "$name.autoIndices", sel.autoIndices, ex["autoIndices"].arr().map { it.int() })
            r.exact(qe, "$name.eligible", sel.eligibleIndices, ex["eligibleIndices"].arr().map { it.int() })
            r.exact(qe, "$name.summary null", sel.indices.isEmpty(), sum is kotlinx.serialization.json.JsonNull)
            if (sel.indices.isNotEmpty() && sum !is kotlinx.serialization.json.JsonNull) {
                val qk2 = r.q("$label.KPIs (selection)", "1e-6 abs+rel")
                val m = meanKpis(sel.indices.map { od[it].result.kpis })
                val sp = spreadKpis(sel.indices.map { od[it].result.kpis })
                for (id in KPI_IDS) { r.num(qk2, "$name.mean.$id", m[id], sum["mean"][id].dblOrNull(), 1e-6, 1e-6); r.num(qk2, "$name.spread.$id", sp[id], sum["spread"][id].dblOrNull(), 1e-6, 1e-6) }
                cmpOd("$name.od", meanODiagram(sel.indices.map { od[it].result.odiagram!! }), sum["odiagram"])
            }
        }
        cmpSel("auto", selectStrokes(cands), e["auto"]["selection"], e["auto"]["summary"])
        cmpSel("manual", selectStrokes(cands, e["manual"]["input"].arr().map { it.int() }), e["manual"]["selection"], e["manual"]["summary"])
    }

    /** KPIs, O-diagram, summary, web, comparison and sequence/timing in ms against the lab (phase 4). */
    private fun compareMetrics(c: Ctx, label: String, cycles: List<Cycle>, assessed: AssessedStrokes, e: JsonElement) {
        val r = c.report
        val qe = r.q("$label.KPIs (valid/reason)", "exact")
        val qk = r.q("$label.KPIs", "1e-6 abs+rel")
        val qo = r.q("$label.O-diagram", "1e-6 abs+rel")
        val qtn0 = r.q("$label.phase calibration", "1e-9 abs")
        val ek = e["kpis"].arr()
        r.exact(qe, "count", assessed.profiles.size, ek.size)
        fun cmpKpis(where: String, mine: Kpis, ex: JsonElement) {
            for (id in KPI_IDS) r.num(qk, "$where.$id", mine[id], ex[id].dblOrNull(), 1e-6, 1e-6)
        }
        fun cmpCurve(where: String, mine: Curve, ex: JsonElement) {
            r.exact(qe, "$where.len", mine.size, ex.arr().size)
            mine.forEachIndexed { i, v -> r.num(qo, "$where[$i]", v, ex.arr()[i].dblOrNull(), 1e-6, 1e-6) }
        }
        fun cmpOd(where: String, od: ODiagram?, ex: JsonElement) {
            r.exact(qe, "$where null", od == null, ex is kotlinx.serialization.json.JsonNull)
            if (od == null || ex is kotlinx.serialization.json.JsonNull) return
            for ((side, bp) in listOf("drive" to od.drive, "recovery" to od.recovery)) {
                cmpCurve("$where.$side.handle", bp.handle, ex[side]["handle"]); cmpCurve("$where.$side.legs", bp.legs, ex[side]["legs"])
                cmpCurve("$where.$side.trunk", bp.trunk, ex[side]["trunk"]); cmpCurve("$where.$side.arms", bp.arms, ex[side]["arms"])
                cmpCurve("$where.$side.rest", bp.rest, ex[side]["rest"])
            }
        }
        val results = cycles.mapIndexed { k, cy -> strokeKpis(assessed.series[k], cy) }
        results.forEachIndexed { k, res ->
            val x = ek[k]
            r.exact(qe, "k$k.valid", res.valid, x["valid"].bool())
            r.exact(qe, "k$k.reason", res.reason?.id, x["reason"].strOrNull())
            r.num(qk, "k$k.drift", res.drift, x["drift"].dblOrNull(), 1e-6, 1e-6)
            cmpKpis("k$k", res.kpis, x["kpis"])
            cmpOd("k$k.od", res.odiagram, x["odiagram"])
        }
        val good = results.indices.filter { results[it].valid && assessed.profiles[it].quality?.reliable == true }
        val es = e["kpiSummary"]
        r.exact(qe, "summary.n", good.size, es["n"].int())
        val mean = if (good.isNotEmpty()) meanKpis(good.map { results[it].kpis }) else null
        r.exact(qe, "summary.mean null", mean == null, es["mean"] is kotlinx.serialization.json.JsonNull)
        if (mean != null) {
            cmpKpis("mean", mean, es["mean"])
            cmpKpis("spread", spreadKpis(good.map { results[it].kpis }), es["spread"])
            cmpOd("meanOd", meanODiagram(good.map { results[it].odiagram!! }), es["odiagram"])
            if (results.isNotEmpty() && results[0].valid) {
                val web = webValues(results[0].kpis, mean)
                r.exact(qe, "web.len", web.size, es["web"].arr().size)
                web.forEachIndexed { i, v -> r.num(qk, "web[$i]", v, es["web"].arr()[i].dblOrNull(), 1e-6, 1e-6) }
                val cmp = compareKpis(results[0].kpis, mean)
                cmp.forEachIndexed { i, row ->
                    val ex = es["compare"].arr()[i]
                    r.exact(qe, "compare[$i].verdict", row.verdict.id, ex["verdict"].str())
                    r.num(qk, "compare[$i].diff", row.diffPct, ex["diffPct"].dblOrNull(), 1e-6, 1e-6)
                }
            }
        }
        // phase calibration
        for ((nm, cal) in listOf("hand" to PhaseCalibrations.HAND, "cycle" to PhaseCalibrations.CYCLE)) {
            cycles.forEachIndexed { k, cy ->
                val m = calibrateCycle(cy, cal)
                val x = e["calibrated"][nm].arr()[k]
                r.num(qtn0, "cal.$nm[$k].catch", m.catchSec, x["catchSec"].dbl(), 1e-9)
                r.num(qtn0, "cal.$nm[$k].finish", m.finishSec, x["finishSec"].dbl(), 1e-9)
                r.num(qtn0, "cal.$nm[$k].next", m.nextCatchSec, x["nextCatchSec"].dbl(), 1e-9)
            }
        }
        // sequence and timing in ms
        val qt = r.q("$label.sequence-timing (verdict)", "exact")
        val qtn = r.q("$label.sequence-timing (ms)", "1e-6 abs+rel")
        val et = e["timing"].arr()
        assessed.profiles.forEachIndexed { k, pr ->
            val t = sequenceTiming(pr)
            val x = et[k]
            r.exact(qt, "t$k.drive", t.drive.id, x["drive"].str())
            r.exact(qt, "t$k.recovery", t.recovery.id, x["recovery"].str())
            r.exact(qt, "t$k.statement", t.statement.id, x["statement"].str())
            r.exact(qt, "t$k.driveFindings", t.driveFindings.map { it.kind.id }, x["driveFindings"].arr().map { it["kind"].str() })
            r.exact(qt, "t$k.recoveryFindings", t.recoveryFindings.map { it.kind.id }, x["recoveryFindings"].arr().map { it["kind"].str() })
            r.num(qtn, "t$k.driveMs", t.driveMs, x["driveMs"].dbl(), 1e-6, 1e-6)
            r.num(qtn, "t$k.recoveryMs", t.recoveryMs, x["recoveryMs"].dbl(), 1e-6, 1e-6)
            for ((nm, mine) in listOf("drivePeakMs" to t.drivePeakMs, "recoveryPeakMs" to t.recoveryPeakMs, "driveOnsetMs" to t.driveOnsetMs, "recoveryOnsetMs" to t.recoveryOnsetMs)) {
                for (sg in SegmentName.entries) r.num(qtn, "t$k.$nm.${sg.id}", mine[sg], x[nm][sg.id].dblOrNull(), 1e-6, 1e-6)
            }
            t.driveFindings.forEachIndexed { i, f -> r.num(qtn, "t$k.driveFindings[$i]", f.leadMs, x["driveFindings"].arr()[i]["leadMs"].dbl(), 1e-6, 1e-6); r.exact(qt, "t$k.driveFindings[$i].firm", f.firm, x["driveFindings"].arr()[i]["firm"].bool()) }
            t.recoveryFindings.forEachIndexed { i, f -> r.num(qtn, "t$k.recoveryFindings[$i]", f.leadMs, x["recoveryFindings"].arr()[i]["leadMs"].dbl(), 1e-6, 1e-6); r.exact(qt, "t$k.recoveryFindings[$i].firm", f.firm, x["recoveryFindings"].arr()[i]["firm"].bool()) }
        }
    }

    private fun scenario(c: Ctx, name: String) {
        val r = c.report
        val side = sideOf(c)
        val e = c.exp["scenarios"][name]
        val cycles = e["cycles"].arr().map { Cycle(it["catchSec"].dbl(), it["finishSec"].dbl(), it["nextCatchSec"].dbl()) }
        val label = "scn.$name"
        // boat frame with the hull result from the input
        val boat = buildBoatFrame(c.frames, 0, side, c.width, c.height, c.base.boat)
        compareBoat(c, "$label.boat", boat, e["boat"])
        val tapPoint = Golden.footTap(c.doc["input"])
        val tapBoat = if (c.frames.any { it.tap != null }) buildBoatFrame(c.frames, 0, side, c.width, c.height, c.base.boat, 2.4, BoatKind.Tap) else null
        r.exact(r.q("$label.tapBoat present", "exact"), "tapBoat", tapBoat != null, e.opt("tapBoat") != null)
        if (tapBoat != null) compareBoat(c, "$label.tapFrame", tapBoat, e["tapBoat"])
        val tr = c.track
        compareSeries(c, "$label.series(hull)", segmentSeries(c.frames, 0, side, tr.direction, c.width, c.height, c.mv, DEFAULT_SEGMENT_PARAMS, boat), e["series"])
        compareSeries(c, "$label.series(hip mean)", segmentSeries(c.frames, 0, side, tr.direction, c.width, c.height, c.mv, DEFAULT_SEGMENT_PARAMS, null), e["seriesHipMean"])
        val catches = cycles.map { it.catchSec }
        compareLegs(c, "$label.legs", legModel(c.frames, 0, side, c.width, c.height, c.mv, DEFAULT_LEG_PARAMS, catches, boat, true, LegExtra(tapBoat, tapPoint)), e["legs"])
        compareLegs(c, "$label.legs(hip mean)", legModel(c.frames, 0, side, c.width, c.height, c.mv, DEFAULT_LEG_PARAMS, catches, null), e["legsHipMean"])
        val assessed = assessedProfiles(c.frames, 0, side, tr.direction, c.width, c.height, c.mv, cycles, c.base.boat, tapPoint = tapPoint)
        compareProfiles(c, "$label.profiles", assessed.profiles, e)
        // the leg model from the assessment is the same as the displayed one
        compareLegs(c, "$label.legs(assessed)", assessed.legs, e["legs"])
        compareMetrics(c, label, cycles, assessed, e)
        compareOdSummary(c, label, cycles, assessed, e["odSummary"])
        finish(c, label)
    }

    // ---- 9. follow camera ----
    private fun roi(c: Ctx) {
        val r = c.report
        val i0 = c.doc["roiInitial"]
        val tracker = RoiTracker(Roi(i0["x"].dbl(), i0["y"].dbl(), i0["w"].dbl(), i0["h"].dbl()), DEFAULT_ROI_PARAMS, RoiTrackerContext(c.width, c.height, c.fps))
        val er = c.exp["roi"]["rois"].arr()
        val ew = c.exp["roi"]["wide"].arr()
        val q = r.q("roi.frame", "1e-6 abs")
        val qw = r.q("roi.wide crop", "1e-6 abs")
        c.frames.forEachIndexed { i, f ->
            val k = tracker.roi
            val a = er[i].arr()
            r.num(q, "roi[$i].x", k.x, a[0].dbl(), 1e-6); r.num(q, "roi[$i].y", k.y, a[1].dbl(), 1e-6)
            r.num(q, "roi[$i].w", k.w, a[2].dbl(), 1e-6); r.num(q, "roi[$i].h", k.h, a[3].dbl(), 1e-6)
            val w = wideWindow(k, DEFAULT_ROI_PARAMS.roiWidthTorsos, c.track.direction, c.width, c.height)
            val b = ew[i].arr()
            r.num(qw, "wide[$i].x", w.x, b[0].dbl(), 1e-6); r.num(qw, "wide[$i].y", w.y, b[1].dbl(), 1e-6)
            r.num(qw, "wide[$i].w", w.w, b[2].dbl(), 1e-6); r.num(qw, "wide[$i].h", w.h, b[3].dbl(), 1e-6)
            tracker.update(f.persons.getOrNull(0)?.raw)
        }
        finish(c, "roi.")
    }
}
