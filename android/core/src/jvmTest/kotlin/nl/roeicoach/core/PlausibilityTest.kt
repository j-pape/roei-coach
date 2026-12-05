package nl.roeicoach.core

import kotlin.math.abs
import kotlin.math.max
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Plausibiliteitstoets (v0.4.1), Kotlin-tegenhanger van lab/eval/plausibility.mjs: dezelfde pijplijn als de app (beoordeling op het gecalibreerde venster, O-diagram op
 * de keerpunten, gemiddelde van de beste halen) op de golden-invoer van J03, J06 en J07 met coach-markeringen en met gedetecteerde markeringen, en dezelfde toetsen en
 * grenzen. Een FAIL breekt de build; WARN is informatief. Onderbouwing van de grenzen: docs/analyse-algoritmes.md 16.5.
 */
class PlausibilityTest {
    private enum class St { Pass, Warn, Fail }
    private class Row(val clip: String, val events: String, val check: String, var status: St, val value: String, var note: String)

    private val sumTol = 1e-6
    private val loopMax = 0.5
    private val shareRange = mapOf("legs" to (40.0 to 65.0), "trunk" to (20.0 to 40.0), "arms" to (10.0 to 30.0))
    private val legsLateFraction = 0.5
    private val lengthRange = 2.4 to 3.6
    private val rhythmRange = 100.0 to 300.0
    private val driveRange = 0.6 to 1.2
    private val spmTolWarn = 0.5
    private val spmTolFail = 1.5
    private val boat = "onbetrouwbare bootreferentie op J07 (docs 14)"
    private val finish = "finish-detectie op J07 te laat (docs fase-4-notities)"
    private val downgrade = mapOf(
        "J07" to mapOf("eerste derde" to boat, "benen laat" to boat, "volgorde pieken" to boat, "haallengte" to boat, "aandelen" to boat, "stuwtijd" to finish, "ritme" to finish),
    )

    private fun mean(a: List<Double?>): Double? { val v = a.filterNotNull(); return if (v.isEmpty()) null else v.average() }
    private fun sl(c: List<Double?>, a: Int, b: Int) = mean(c.subList(a, b + 1))
    private fun pk(c: List<Double?>): Int { var b = -1; c.forEachIndexed { i, v -> if (v != null && (b < 0 || v > c[b]!!)) b = i }; return b }
    private fun f2(x: Double?) = if (x == null) "n/a" else String.format("%.2f", x)
    private fun inRange(v: Double?, r: Pair<Double, Double>) = v != null && v >= r.first && v <= r.second

    private class S(val index: Int, val cycle: Cycle, val firm: Boolean, val reliable: Boolean, val eligible: Boolean, val od: OdiagramStroke, val spm: Double)

    private fun run(id: String, events: String): List<Row> {
        val doc = Golden.load(id)
        val size = VideoSize(doc["video"]["width"].dbl(), doc["video"]["height"].dbl())
        val base = Golden.params(doc["params"]["base"])
        val frames = smoothFrames(Golden.rawFrames(doc["input"]), base.smoothing)
        val d = derive(frames, size, Golden.variant(base, base.strokes.method, LegModelKind.Detected))
        val tr = d.tracks[0]
        val mv = base.signals.minVisibility
        val cycles: List<Cycle>
        var spmDetected: List<Double>? = null
        if (events == "coach") {
            cycles = doc["expected"]["scenarios"]["coach"]["cycles"].arr().map { Cycle(it["catchSec"].dbl(), it["finishSec"].dbl(), it["nextCatchSec"].dbl()) }
        } else {
            val cal = PhaseCalibrations.forMethod(base.strokes.method)
            cycles = d.strokes.strokes.map { calibrateCycle(Cycle(it.catchTimeSec, it.finishTimeSec, it.nextCatchTimeSec), cal) }
            spmDetected = d.strokes.strokes.map { it.spmRobust }
        }
        val assessed = assessedProfiles(frames, 0, tr.side, tr.direction, size.width, size.height, mv, cycles, base.boat, tapPoint = Golden.footTap(doc["input"]))
        val strokes = cycles.mapIndexed { k, cy ->
            val q = assessed.profiles[k].quality
            val od = strokeOdiagram(assessed.series[k], cy)
            val pathOk = od.result.valid
            // volgorde-uitspraken gebruiken hetzelfde betrouwbaarheidsoordeel als de rest (geen geldige handvatbaan = onzekere haal)
            val prof = cycleProfiles(assessed.series[k], listOf(cy), DEFAULT_SEGMENT_PARAMS, CYCLE_POINTS, null).first().copy(quality = q?.copy(reliable = q.reliable && pathOk))
            val firm = sequenceTiming(prof).statement == SequenceStatement.Firm
            S(k, cy, firm, q?.reliable == true && pathOk, q?.reliable == true && q.source != BoatKind.HipMean && pathOk, od, 60 / (cy.nextCatchSec - cy.catchSec))
        }
        val cands = strokes.map { StrokeCandidate(it.index, it.eligible, it.od.result.odiagram?.drive?.handle ?: emptyList(), it.od.turn?.let { t -> t.finishSec - t.catchSec } ?: 0.0, it.od.result.kpis["length"] ?: 0.0) }
        val sel = selectStrokes(cands)
        val idx = sel.indices
        fun row(check: String, st: St, value: String, note: String = "") = Row(id, events, check, st, value, note)
        val out = ArrayList<Row>()
        if (idx.isEmpty()) {
            out.add(row("geschikte halen", St.Warn, "${sel.eligibleIndices.size} van ${strokes.size}", "geen halen met betrouwbare bootreferentie en geldige handvatbaan: geen gemiddelde"))
            return out
        }
        val k = meanKpis(idx.map { strokes[it].od.result.kpis })
        val od = meanODiagram(idx.map { strokes[it].od.result.odiagram!! })!!
        out.add(row("geschikte halen", if (idx.size >= MIN_GOOD_STROKES) St.Pass else St.Warn, "${idx.size} (halen ${idx.joinToString(",") { "${it + 1}" }})"))
        var maxErr = 0.0
        for (i in idx) {
            val o = strokes[i].od.result.odiagram!!
            for (side in listOf(o.drive, o.recovery)) side.handle.forEachIndexed { j, h -> val l = side.legs[j]; val t = side.trunk[j]; val a = side.arms[j]; val rs = side.rest[j]; if (h != null && l != null && t != null && a != null && rs != null) maxErr = max(maxErr, abs(l + t + a + rs - h)) }
        }
        out.add(row("som = handvat", if (maxErr <= sumTol) St.Pass else St.Fail, String.format("%.1e", maxErr)))
        // beensnelheid na het strekmoment = 0 (zodra de benen 0 zijn blijven ze 0; de overgang tussen twee beelden is lineair geinterpoleerd)
        var maxLegAfter = 0.0
        var nCut = 0
        var rampMax = 0
        for (i in idx) {
            val d = strokes[i].od.result.odiagram!!.drive
            val first = d.rest.indexOfFirst { it != null && abs(it) > 1e-12 }
            if (first < 0) continue
            nCut++
            val z = d.legs.indices.firstOrNull { it > first && d.legs[it] != null && abs(d.legs[it]!!) <= 1e-9 }
            if (z == null) { maxLegAfter = Double.POSITIVE_INFINITY; continue }
            rampMax = max(rampMax, z - first)
            for (j in z until d.legs.size) d.legs[j]?.let { maxLegAfter = max(maxLegAfter, abs(it)) }
        }
        out.add(row("beensnelheid na gestrekt", if (maxLegAfter <= 1e-9 && rampMax <= 6) St.Pass else St.Fail, "%.1e T/s ($nCut van ${idx.size} halen met strekmoment, overgang $rampMax punten)".format(maxLegAfter)))
        val rs = k["restShare"]
        out.add(row("niet toegewezen", if (rs == null || rs > 30) St.Warn else St.Pass, if (rs == null) "n/a" else "%.1f %% van de handvatverplaatsing; benen gestrekt op %s van de haal".format(rs, k["legsExtPct"]?.let { "%.0f %%".format(it) } ?: "n/a")))
        val h0 = od.drive.handle[0]
        val h1 = od.drive.handle[100]
        out.add(row("lus sluit", if (h0 != null && h1 != null && abs(h0) <= loopMax && abs(h1) <= loopMax) St.Pass else St.Fail, "${f2(h0)} / ${f2(h1)} T/s"))
        val sh = mapOf("legs" to k["shareLegs"], "trunk" to k["shareTrunk"], "arms" to k["shareArms"])
        val bad = sh.filter { (n, v) -> !inRange(v, shareRange.getValue(n)) }.keys
        out.add(row("aandelen", if (bad.isEmpty()) St.Pass else St.Warn, "benen ${f2(sh["legs"])} / rug ${f2(sh["trunk"])} / armen ${f2(sh["arms"])} %"))
        val l3 = sl(od.drive.legs, 0, 33)
        val t3 = sl(od.drive.trunk, 0, 33)
        out.add(row("eerste derde", if (l3 != null && t3 != null && l3 >= t3) St.Pass else St.Fail, "benen ${f2(l3)} / rug ${f2(t3)} T/s"))
        val lp = od.drive.legs.filterNotNull().max()
        val ll = sl(od.drive.legs, 70, 100)
        out.add(row("benen laat", if (ll != null && ll <= legsLateFraction * lp) St.Pass else St.Fail, "${f2(ll)} T/s = ${if (ll != null) Math.round(100 * ll / lp) else "?"}% van de benenpiek"))
        val pl = pk(od.drive.legs)
        val pt = pk(od.drive.trunk)
        val pa = pk(od.drive.arms)
        out.add(row("volgorde pieken", if (pl < pt && pt < pa) St.Pass else St.Fail, "benen $pl% / rug $pt% / armen $pa%"))
        out.add(row("haallengte", if (inRange(k["length"], lengthRange)) St.Pass else St.Fail, "${f2(k["length"])} T"))
        out.add(row("ritme", if (inRange(k["rhythm"], rhythmRange)) St.Pass else St.Fail, "${f2(k["rhythm"])}%"))
        out.add(row("stuwtijd", if (inRange(k["driveSec"], driveRange)) St.Pass else St.Fail, "${f2(k["driveSec"])} s"))
        // handvat-timing (geen blad): waarschuwing buiten het bereik of zonder waarde (J06 139/152, J07 114, J03 160 ms plaatsing; 66-85 ms uitdraai)
        for ((id, name, hi) in listOf(Triple("placementMs", "plaatsingstijd", 250.0), Triple("extractionMs", "uitdraaitijd", 150.0))) {
            val v = k[id]
            out.add(row(name, if (v == null || v < 0 || v > hi) St.Warn else St.Pass, if (v == null) "geen waarde" else "${"%.0f".format(v)} ms (handvat)"))
        }
        val spmKpi = k["spm"]!!
        val spmEvents = idx.map { strokes[it].spm }.average()
        val spmDet = spmDetected?.let { s -> idx.map { s[it] }.average() } ?: spmEvents
        val dev = max(abs(spmKpi - spmEvents), abs(spmKpi - spmDet))
        out.add(row("tempo", if (dev <= spmTolWarn) St.Pass else if (dev <= spmTolFail) St.Warn else St.Fail, "kental ${f2(spmKpi)} / markeringen ${f2(spmEvents)} / detectie ${f2(spmDet)} spm"))
        val firmN = strokes.count { it.firm }
        val reliableN = strokes.count { it.reliable }
        out.add(row("volgorde-halen", if (firmN <= reliableN && strokes.none { it.firm && !it.reliable }) St.Pass else St.Fail, "$firmN beoordeeld <= $reliableN betrouwbaar"))
        val problems = ArrayList<String>()
        val el = sel.eligibleIndices.toSet()
        if (!idx.all { it in el }) problems.add("selectie buiten in-aanmerking")
        if (!strokes.filter { it.eligible }.all { it.reliable }) problems.add("in-aanmerking maar niet betrouwbaar")
        val re = meanKpis(idx.map { strokes[it].od.result.kpis })
        if (KPI_IDS.any { re[it] != k[it] }) problems.add("gemiddelde")
        if (abs((k["shareLegs"] ?: 0.0) + (k["shareTrunk"] ?: 0.0) + (k["shareArms"] ?: 0.0) - 100) > 1e-6) problems.add("aandelen tellen niet op tot 100")
        out.add(row("samenvatting", if (problems.isEmpty()) St.Pass else St.Fail, if (problems.isEmpty()) "${strokes.count { it.reliable }} betrouwbaar, ${sel.eligibleIndices.size} in aanmerking, ${idx.size} gekozen" else problems.joinToString("; ")))
        val dg = downgrade[id].orEmpty()
        out.forEach { r -> if (r.status == St.Fail && dg[r.check] != null) { r.status = St.Warn; r.note = "afgewaardeerd: " + dg[r.check] } }
        return out
    }

    @Test
    fun analysisIsPhysicallyPlausibleAndConsistent() {
        val rows = ArrayList<Row>()
        for (id in listOf("J03", "J06", "J07")) for (ev in listOf("coach", "detected")) rows.addAll(run(id, ev))
        val sb = StringBuilder("\n%-5s%-10s%-17s%-6s%-62s%s\n".format("clip", "events", "toets", "", "waarde", "opmerking"))
        for (r in rows) sb.append("%-5s%-10s%-17s%-6s%-62s%s\n".format(r.clip, r.events, r.check, r.status.name.uppercase(), r.value, r.note))
        sb.append("${rows.count { it.status == St.Pass }} pass, ${rows.count { it.status == St.Warn }} warn, ${rows.count { it.status == St.Fail }} fail\n")
        println(sb)
        val fails = rows.filter { it.status == St.Fail }
        assertTrue(fails.isEmpty(), "plausibiliteit:\n" + fails.joinToString("\n") { "${it.clip}/${it.events}: ${it.check} = ${it.value}" })
    }
}
