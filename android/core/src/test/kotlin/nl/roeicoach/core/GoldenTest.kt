package nl.roeicoach.core

import kotlinx.serialization.json.JsonElement
import org.junit.jupiter.api.DynamicContainer
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue

/**
 * Vergelijkt de Kotlin-kern met de golden data uit het lab (lab/eval/golden.mjs, formaat: docs/golden-data.md).
 * Per clip dezelfde invoer (ruwe landmarks + romp-volgresultaat) door dezelfde pijplijn; uitvoer per onderdeel vergeleken.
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

    @TestFactory
    fun golden(): List<DynamicContainer> = Golden.CLIPS.map { id ->
        val c = Ctx(id)
        val steps = listOf<Pair<String, (Ctx) -> Unit>>(
            "smoothing (One Euro)" to ::smoothing,
            "zijde, richting, signalen" to ::tracksAndSignals,
            "polspoort en polsspoor" to ::wrist,
            "cyclussignaal en periodes" to ::cycleSignal,
            "catch/finish/SPM (hand, cycle, cycle-ik)" to ::strokes,
            "bootkader en heupgemiddelde" to ::boatFrames,
            "scenario detected" to { x -> scenario(x, "detected") },
            "scenario coach" to { x -> scenario(x, "coach") },
            "volgcamera (ROI)" to ::roi,
        )
        DynamicContainer.dynamicContainer(
            "clip $id",
            steps.map { (name, fn) ->
                DynamicTest.dynamicTest(name) { fn(c) }
            } + DynamicTest.dynamicTest("samenvatting") {
                c.report.write()
                println("\n=== Golden clip $id ===\n" + c.report.text() + "\n")
                val fails = c.report.failures("")
                assertTrue(fails.isEmpty(), "afwijkingen t.o.v. golden clip $id:\n" + fails.joinToString("\n"))
            },
        )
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
            assertEquals(persons.size, c.frames[idx].persons.size, "aantal personen frame $i")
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

    // ---- 2. zijde, richting, signalen ----
    private fun tracksAndSignals(c: Ctx) {
        val r = c.report
        val tracks = c.exp["tracks"].arr()
        assertEquals(tracks.size, c.derivedHand.tracks.size, "aantal tracks")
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
                assertEquals(e.size, mine.size, "lengte $name")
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

    // ---- 3. pols ----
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

    // ---- 4. cyclussignaal en periodeschatting ----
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
        assertEquals(ep.size, per.size, "aantal periodeschattingen")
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
        val qn = r.q("strokes.$label.aantal", "exact")
        r.exact(qn, "catches", mine.catches.size, ec.size)
        r.exact(qn, "finishes", mine.finishes.size, ef.size)
        r.exact(qn, "strokes", mine.strokes.size, es.size)
        if (mine.catches.size != ec.size || mine.finishes.size != ef.size || mine.strokes.size != es.size) return
        val qt = r.q("strokes.$label.catch/finish tijd (s)", "1e-6 s")
        val qv = r.q("strokes.$label.event waarde", "1e-6 abs+rel")
        mine.catches.forEachIndexed { i, e ->
            r.num(qt, "catch[$i]", e.timeSec, ec[i]["t"].dbl(), 1e-6)
            r.num(qv, "catch[$i].v", e.value.takeUnless { it.isNaN() }, ec[i]["v"].dblOrNull(), 1e-6, 1e-6)
        }
        mine.finishes.forEachIndexed { i, e ->
            r.num(qt, "finish[$i]", e.timeSec, ef[i]["t"].dbl(), 1e-6)
            r.num(qv, "finish[$i].v", e.value.takeUnless { it.isNaN() }, ef[i]["v"].dblOrNull(), 1e-6, 1e-6)
        }
        val qs = r.q("strokes.$label.SPM", "0.05")
        val qd = r.q("strokes.$label.duur/rolling", "1e-6 abs+rel")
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

    // ---- 6. bootkader en heupgemiddelde ----
    private fun compareBoat(c: Ctx, label: String, b: BoatFrame, e: JsonElement) {
        val r = c.report
        r.exact(r.q("boat.$label.source", "exact"), "source", b.source.id, e["source"].str())
        val eo = e["offset"].arr()
        val qo = r.q("boat.$label.offset (px)", "1e-6 abs+rel")
        val qc = r.q("boat.$label.vertrouwen/bron", "1e-9 / exact")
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
        compareBoat(c, "hipMeanKader", buildHipMeanBoat(c.frames, 0, side, c.width, c.height), hm["boat"])
        finish(c, "boat.")
        finish(c, "hipMean")
    }

    // ---- 7. scenario: segmentreeksen, beenmodel, profielen, kwaliteit ----
    private fun compareSeries(c: Ctx, label: String, s: SegmentSeries, e: JsonElement) {
        val r = c.report
        val q = r.q("$label.snelheid (rompl./s)", "1e-4 abs")
        fun cmp(name: String, mine: List<Double?>) {
            val a = e[name].arr()
            for (i in mine.indices) r.num(q, "$name[$i]", mine[i], a[i].dblOrNull(), 1e-4)
        }
        cmp("legs", s.legs); cmp("trunk", s.trunk); cmp("arms", s.arms); cmp("handle", s.handle)
        r.num(r.q("$label.torsoPx", "1e-6 abs+rel"), "torsoPx", s.torsoPx, e["torsoPx"].dbl(), 1e-6, 1e-6)
        val qa = r.q("$label.armsDerived", "exact")
        for (i in s.armsDerived.indices) r.exact(qa, "armsDerived[$i]", s.armsDerived[i], e["armsDerived"].arr()[i].int() == 1)
    }

    private fun compareLegs(c: Ctx, label: String, m: LegModel, e: JsonElement) {
        val r = c.report
        val T = m.torsoPx
        val qk = r.q("$label.knie/voetpunt (rompl.)", "1e-3 T")
        val ek = e["knee"].arr()
        val ef = e["foot"].arr()
        val er = e["footRel"].arr()
        val ecf = e["footConfidence"].arr()
        val eref = e["ref"].arr()
        val qm = r.q("$label.ref/vertrouwen", "exact / 1e-9")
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
        r.exact(r.q("$label.anchor.used/bron", "exact"), "used", m.anchorInfo.used, an["used"].str())
        r.exact(r.q("$label.anchor.used/bron", "exact"), "boatSource", m.anchorInfo.boatSource.id, an["boatSource"].str())
        val est = an["est"]
        r.exact(r.q("$label.anchor.used/bron", "exact"), "est null", m.anchorInfo.estimate == null, est is kotlinx.serialization.json.JsonNull)
        if (m.anchorInfo.estimate != null && est !is kotlinx.serialization.json.JsonNull) {
            r.num(qs, "anchor.est.x", m.anchorInfo.estimate!!.value.x, est["value"].ptOrNull()!!.x, 1e-6, 1e-6)
            r.num(qs, "anchor.est.y", m.anchorInfo.estimate!!.value.y, est["value"].ptOrNull()!!.y, 1e-6, 1e-6)
            r.num(qs, "anchor.est.conf", m.anchorInfo.estimate!!.confidence, est["confidence"].dbl(), 1e-9)
            r.exact(r.q("$label.anchor.used/bron", "exact"), "est.source", m.anchorInfo.estimate!!.source, est["source"].str())
        }
        val es = e["strokes"].arr()
        val qst = r.q("$label.slagoordeel (ref/onzeker)", "exact")
        r.exact(qst, "aantal", m.strokes.size, es.size)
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
        assertEquals(a.size, mine.size, "$label lengte")
        for (i in mine.indices) c.report.num(q, "$where[$i]", mine[i], a[i].dblOrNull(), 1e-4)
    }

    private fun compareProfiles(c: Ctx, label: String, profiles: List<CycleProfile>, e: JsonElement) {
        val r = c.report
        val ep = e["profiles"].arr()
        val qn = r.q("$label.aantal", "exact")
        r.exact(qn, "profielen", profiles.size, ep.size)
        if (profiles.size != ep.size) return
        val qc = r.q("$label.curven (rompl./s)", "1e-4 abs")
        val qp = r.q("$label.piektijden (%)", "1e-6 abs")
        val qq = r.q("$label.kwaliteitsoordeel", "exact")
        val qm = r.q("$label.kwaliteit metrics", "1e-6 abs+rel")
        profiles.forEachIndexed { i, p ->
            val x = ep[i]
            r.exact(qq, "p$i.valid", p.valid, x["valid"].bool())
            r.num(qm, "p$i.finishFrac", p.finishFrac, x["finishFrac"].dbl(), 1e-9)
            r.num(qm, "p$i.armsDerivedFraction", p.armsDerivedFraction, x["armsDerivedFraction"].dbl(), 1e-9)
            profileSeries(c, "legs", p.legs, x["legs"], qc, "p$i.legs")
            profileSeries(c, "trunk", p.trunk, x["trunk"], qc, "p$i.trunk")
            profileSeries(c, "arms", p.arms, x["arms"], qc, "p$i.arms")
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
        // gemiddelde profielen (ghost)
        fun cmpAvg(name: String, avg: CycleAverage?, ex: JsonElement) {
            val q = r.q("$label.gemiddelde", "1e-4 abs")
            r.exact(r.q("$label.aantal", "exact"), "$name null", avg == null, ex is kotlinx.serialization.json.JsonNull)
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

    private fun scenario(c: Ctx, name: String) {
        val r = c.report
        val side = sideOf(c)
        val e = c.exp["scenarios"][name]
        val cycles = e["cycles"].arr().map { Cycle(it["catchSec"].dbl(), it["finishSec"].dbl(), it["nextCatchSec"].dbl()) }
        val label = "scn.$name"
        // bootkader met de hull-uitkomst uit de invoer
        val boat = buildBoatFrame(c.frames, 0, side, c.width, c.height, c.base.boat)
        compareBoat(c, "$label.boot", boat, e["boat"])
        val tapPoint = Golden.footTap(c.doc["input"])
        val tapBoat = if (c.frames.any { it.tap != null }) buildBoatFrame(c.frames, 0, side, c.width, c.height, c.base.boat, 2.4, BoatKind.Tap) else null
        r.exact(r.q("$label.tapBoat aanwezig", "exact"), "tapBoat", tapBoat != null, e.opt("tapBoat") != null)
        if (tapBoat != null) compareBoat(c, "$label.tapkader", tapBoat, e["tapBoat"])
        val tr = c.track
        compareSeries(c, "$label.serie(hull)", segmentSeries(c.frames, 0, side, tr.direction, c.width, c.height, c.mv, DEFAULT_SEGMENT_PARAMS, boat), e["series"])
        compareSeries(c, "$label.serie(heupgem.)", segmentSeries(c.frames, 0, side, tr.direction, c.width, c.height, c.mv, DEFAULT_SEGMENT_PARAMS, null), e["seriesHipMean"])
        val catches = cycles.map { it.catchSec }
        compareLegs(c, "$label.benen", legModel(c.frames, 0, side, c.width, c.height, c.mv, DEFAULT_LEG_PARAMS, catches, boat, true, LegExtra(tapBoat, tapPoint)), e["legs"])
        compareLegs(c, "$label.benen(heupgem.)", legModel(c.frames, 0, side, c.width, c.height, c.mv, DEFAULT_LEG_PARAMS, catches, null), e["legsHipMean"])
        val assessed = assessedProfiles(c.frames, 0, side, tr.direction, c.width, c.height, c.mv, cycles, c.base.boat, tapPoint = tapPoint)
        compareProfiles(c, "$label.profielen", assessed.profiles, e)
        // het beenmodel uit de beoordeling is hetzelfde als het getoonde
        compareLegs(c, "$label.benen(assessed)", assessed.legs, e["legs"])
        finish(c, label)
    }

    // ---- 9. volgcamera ----
    private fun roi(c: Ctx) {
        val r = c.report
        val i0 = c.doc["roiInitial"]
        val tracker = RoiTracker(Roi(i0["x"].dbl(), i0["y"].dbl(), i0["w"].dbl(), i0["h"].dbl()), DEFAULT_ROI_PARAMS, RoiTrackerContext(c.width, c.height, c.fps))
        val er = c.exp["roi"]["rois"].arr()
        val ew = c.exp["roi"]["wide"].arr()
        val q = r.q("roi.kader", "1e-6 abs")
        val qw = r.q("roi.brede uitsnede", "1e-6 abs")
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
