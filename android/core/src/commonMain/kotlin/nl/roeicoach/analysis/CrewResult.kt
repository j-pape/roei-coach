package nl.roeicoach.analysis

import nl.roeicoach.core.AnalysisMode
import nl.roeicoach.core.AnalysisParams
import nl.roeicoach.core.BoatKind
import nl.roeicoach.core.Cycle
import nl.roeicoach.core.CrewKind
import nl.roeicoach.core.CrewSessionKind
import nl.roeicoach.core.CrewGroup
import nl.roeicoach.core.CrewSessionSummary
import nl.roeicoach.core.CrewStatement
import nl.roeicoach.core.CrewStatementInput
import nl.roeicoach.core.CrewStrokeMetrics
import nl.roeicoach.core.CREW_SEGMENTS
import nl.roeicoach.core.CrewSegmentDiff
import nl.roeicoach.core.OarSide
import nl.roeicoach.core.SegDiff
import nl.roeicoach.core.SegmentName
import nl.roeicoach.core.armsBiased
import nl.roeicoach.core.crewGroupMedianReference
import nl.roeicoach.core.crewGroupSummary
import nl.roeicoach.core.crewGroupTiming
import nl.roeicoach.core.crewGroups
import nl.roeicoach.core.crewSegmentDiff
import nl.roeicoach.core.crewSegmentSummary
import nl.roeicoach.core.defaultOarSides
import nl.roeicoach.data.SessionAnalytics
import nl.roeicoach.data.SessionDerived
import nl.roeicoach.core.SeatSignals
import nl.roeicoach.core.StrokeTiming
import nl.roeicoach.core.buildBoatFrame
import nl.roeicoach.core.calibrateCycle
import nl.roeicoach.core.crewMedian
import nl.roeicoach.core.crewStatement
import nl.roeicoach.core.crewStrokeMetrics
import nl.roeicoach.core.pairStrokes
import nl.roeicoach.core.seatSignals
import nl.roeicoach.core.PhaseCalibrations

/** Per stroke of the stroke seat and per other seat: timing and metrics relative to the stroke seat, with the statements (never definitive per stroke). */
class CrewStroke(
    /** Index of the linked stroke of the seat; null = no partner within 0.4 s. */
    val paired: Int?,
    val timing: StrokeTiming,
    val metrics: CrewStrokeMetrics,
    val seatReliable: Boolean,
    val catchStatement: CrewStatement,
    val finishStatement: CrewStatement,
)

class CrewSeatResult(
    val index: Int,
    val result: AnalysisResult,
    val signals: SeatSignals,
    /** Only for seats after the stroke seat. */
    val strokes: List<CrewStroke>,
    val catchSummary: CrewSessionSummary?,
    val finishSummary: CrewSessionSummary?,
    /** Mean SPM (robust) of the seat over the strokes that have an SPM. */
    val meanSpm: Double?,
    val detectedFraction: Double,
    /** Per stroke of the stroke seat: the seat is tracked in at least 90% of the frames in the window of the stroke (0.5 s before the catch up to the next catch). */
    val covered: List<Boolean> = emptyList(),
    /** Frames rejected by the crew rules (other person, outside the stroke seat, crossed order). */
    val vetoedFrames: Int,
    /** Median over the reliable strokes of the placement time (catch) and extraction time (finish), measured at the handle (not the blade), in ms. Informational only. */
    val placementMs: Double? = null,
    val extractionMs: Double? = null,
    /** Metrics, O-diagram (mean of the own selected strokes, `selectStrokes` by the same rules as for a single rower) and sequence timing of this seat. */
    val derived: SessionDerived? = null,
    /** Side of the oar (5c); `None` = sculling. */
    val oar: OarSide = OarSide.None,
    /**
     * The oar hangs on the side facing away from the camera (see `armsBiased`; 6.1: the whole group of this seat): only hip and trunk count in the timing and statements
     * are at most "possible"; segments, O-diagram, web, handle and arm numbers and placement/extraction time are "cannot be assessed from this side" (not computed).
     */
    val armsBiased: Boolean = false,
    /** Index in `CrewResult.groups` of the group (same oar side) this seat belongs to. */
    val group: Int = 0,
    /** Per stroke of the stroke seat: difference per segment relative to the stroke seat (null = no partner, no statement or not reliable); only for seats after the stroke seat. */
    val segments: List<CrewSegmentDiff?> = emptyList(),
    /** Session level per segment event, key `CrewResult.segKey(metric, segment)`; never definitive. */
    val segmentSummaries: Map<String, CrewSessionSummary> = emptyMap(),
) {
    /** Same as [armsBiased]: the seat hangs on the side facing away from the camera (only hip and trunk). */
    val farSide: Boolean get() = armsBiased
}

/** Reference for the timeline and the summary: the stroke seat ("the stroke seat is the truth") or the median of the whole crew ("stroke seat deviates from the rest"). */
enum class CrewReference { Stroke, Crew }

/** Statements per stroke and session level of one seat relative to a chosen reference; never definitive per stroke. */
class SeatTimeline(
    val catchRows: List<CrewStatement>,
    val finishRows: List<CrewStatement>,
    val catchSummary: CrewSessionSummary?,
    val finishSummary: CrewSessionSummary?,
) {
    val verdict: nl.roeicoach.core.CrewVerdict get() = nl.roeicoach.core.crewVerdict(catchSummary, finishSummary)
}

/** Segment events: start and peak of the drive and the recovery. */
enum class SegMetric(val id: String) { DriveOnset("driveOnset"), DrivePeak("drivePeak"), RecoveryOnset("recoveryOnset"), RecoveryPeak("recoveryPeak") }

/**
 * A group of rowers with the oar on the same side (6.1) and what applies only to that group: the calibrated stroke markers of the reference seat (the "stroke" of the group:
 * the rearmost seat) and whether that stroke is reliable, and the offsets per seat and stroke relative to that reference. Sculling: one group with the stroke seat as reference.
 */
class CrewGroupResult(
    val group: CrewGroup,
    val cycles: List<Cycle>,
    val reliable: List<Boolean>,
) {
    val seats: List<Int> get() = group.seats
    val refSeat: Int get() = group.refSeat
    val far: Boolean get() = group.far
    val oar: OarSide get() = group.oar
    /** Crew mean (median) only from three rowers in the group. */
    val hasMedian: Boolean get() = group.hasMedian
    /** A group of one rower has nothing to compare with. */
    val comparable: Boolean get() = group.comparable
    /** Offsets (ms) per event: `[key][seat in the group][stroke]`; the reference seat is 0 everywhere in a reliable stroke. Basis for the crew mean of the group. */
    internal var offsets: Map<String, List<List<Double?>>> = emptyMap()
}

/** Crew outcome: per group of rowers (same oar side) the rearmost seat is the truth; the other seats of the group are compared with it per stroke. */
class CrewResult(
    val fileName: String,
    val seats: List<CrewSeatResult>,
    val groups: List<CrewGroupResult>,
    val boatMeasured: Boolean,
    val direction: Int,
) {
    val stroke: CrewSeatResult get() = seats[0]
    /** Sweep rowing: the oar side differs per seat (otherwise sculling: one group). */
    val sweep: Boolean get() = seats.any { it.oar != OarSide.None }
    /** Stroke markers and reliability of the group of the stroke seat (seat 0); with sculling those of the whole crew. */
    val strokeCycles: List<Cycle> get() = groups[0].cycles
    val strokeReliable: List<Boolean> get() = groups[0].reliable
    fun groupOf(seat: Int): CrewGroupResult = groups[seats[seat].group]
    fun isGroupRef(seat: Int): Boolean = groupOf(seat).refSeat == seat

    /** "stroke seat deviates from the rest": in the group at least two other seats all lie clearly (>= 60 ms, same sign) on the same side of the reference. */
    fun isOutlier(g: CrewGroupResult): Boolean {
        val meds = g.seats.filter { it != g.refSeat }.mapNotNull { k -> val s = seats[k]; listOfNotNull(s.catchSummary, s.finishSummary).filter { it.kind != CrewSessionKind.None && it.medianMs != null }.map { it.medianMs!! }.takeIf { it.isNotEmpty() }?.let { crewMedian(it) } }
        return meds.size >= 2 && (meds.all { it >= 60 } || meds.all { it <= -60 })
    }
    val strokeIsOutlier: Boolean get() = isOutlier(groups[0])

    /** Overall judgement per seat relative to the reference of the group (see `crewVerdict`). */
    fun verdict(seat: Int): nl.roeicoach.core.CrewVerdict = nl.roeicoach.core.crewVerdict(seats[seat].catchSummary, seats[seat].finishSummary)

    /** A crew mean only makes sense from three rowers in the group: the median of two is not a "rest". */
    fun hasCrewReference(g: CrewGroupResult): Boolean = g.hasMedian
    /** Sculling (one group): crew mean from three seats. */
    val hasCrewReference: Boolean get() = groups.any { it.hasMedian }

    private val timelines = HashMap<Pair<CrewReference, Int>, SeatTimeline?>()

    /**
     * Timeline of a seat relative to the chosen reference, within the own group (6.1: never between groups). Reference stroke seat: the seats after the reference of the group (the reference
     * itself: null). Reference crew: every seat of the group, including the reference, relative to the median of the group per stroke, only if the group has at least three rowers (otherwise
     * it falls back to the reference seat); the same statement rules (never definitive per stroke, session with the margins; on the far side at most "possible").
     */
    fun timeline(ref: CrewReference, k: Int): SeatTimeline? = timelines.getOrPut(ref to k) {
        val g = groupOf(k)
        if (ref == CrewReference.Stroke || !g.hasMedian) {
            if (k == g.refSeat) return@getOrPut null
            val s = seats[k]
            SeatTimeline(s.strokes.map { it.catchStatement }, s.strokes.map { it.finishStatement }, s.catchSummary, s.finishSummary)
        } else {
            val o = g.offsets
            val pos = g.seats.indexOf(k)
            fun rows(key: String) = crewGroupMedianReference(o.getValue(key))[pos]
            fun stmts(v: List<Double?>) = v.map { crewStatement(CrewStatementInput(it, it != null)) }
            fun sum(vk: String, tk: String): CrewSessionSummary {
                val v = crewGroupMedianReference(o.getValue(vk))[pos]
                val t = crewGroupMedianReference(o.getValue(tk))[pos]
                val ok = v.indices.filter { v[it] != null }
                return crewGroupSummary(ok.map { v[it]!! }, ok.mapNotNull { t[it] }, g.far)
            }
            SeatTimeline(stmts(rows("catch")), stmts(rows("finish")), sum("catch", "catchTurn"), sum("finish", "finishTurn"))
        }
    }

    /** Overall judgement of a seat relative to the chosen reference. */
    fun verdict(ref: CrewReference, k: Int): nl.roeicoach.core.CrewVerdict = timeline(ref, k)?.verdict ?: nl.roeicoach.core.CrewVerdict.Uncertain

    /** The same "stroke seat deviates from the rest" as `isOutlier`, but relative to the median of the group: the reference itself lies clearly (>= 60 ms, same sign) beside the median in catch and finish. */
    fun deviatesFromMedian(g: CrewGroupResult): Boolean {
        if (!g.hasMedian) return false
        val t = timeline(CrewReference.Crew, g.refSeat) ?: return false
        val m = listOfNotNull(t.catchSummary, t.finishSummary).filter { it.kind != CrewSessionKind.None && it.medianMs != null }.map { it.medianMs!! }
        return m.size == 2 && (m.all { it >= 60 } || m.all { it <= -60 })
    }
    val strokeDeviatesFromMedian: Boolean get() = deviatesFromMedian(groups[0])

    companion object {
        fun segKey(m: SegMetric, s: SegmentName) = "${m.id}.${s.id}"

        /**
         * `oar`: oar side per seat (sweep rowing); empty or too short = sculling. 6.1: the seats are divided into groups per oar side (`crewGroups`) and the timing,
         * the statements and the consistency are determined only within a group, relative to the rearmost seat of the group. A group on the side facing away from the camera uses
         * only hip and trunk, gives at most "possible" and omits segments, O-diagram, web, handle and arm numbers ("cannot be assessed from this side").
         */
        fun compute(fileName: String, raw: CrewRaw, baseParams: AnalysisParams, mode: AnalysisMode = AnalysisMode.Live, oar: List<OarSide> = emptyList(), riderHeightCm: Int? = null): CrewResult {
            val results = raw.seats.map { AnalysisResult.compute(fileName, it, baseParams, mode) }
            val ref = results[0]
            val params = ref.params
            val w = ref.raw.video.width.toDouble()
            val h = ref.raw.video.height.toDouble()
            val mv = params.signals.minVisibility
            val cal = PhaseCalibrations.forMethod(params.strokes.method)
            val track = ref.track
            val boat = ref.assessed?.boat ?: track?.let { buildBoatFrame(ref.frames, it.personIndex, it.side, w, h, params.boat) }
            val measured = boat != null && boat.source != BoatKind.HipMean
            fun handleTiming(r: AnalysisResult, id: String): Double? {
                val a = r.assessed ?: return null
                val v = r.cycles.indices.mapNotNull { i ->
                    if (a.profiles.getOrNull(i)?.quality?.reliable != true || a.series.getOrNull(i) == null) null
                    else nl.roeicoach.core.strokeOdiagram(a.series[i], calibrateCycle(r.cycles[i], cal)).result.kpis[id]
                }
                return crewMedian(v)
            }
            val n = results.size
            val dir = track?.direction ?: raw.direction
            val sides = List(n) { oar.getOrNull(it) ?: OarSide.None }
            val groups = crewGroups(sides, n, dir)
            val derived = results.map { SessionAnalytics.derive(it, riderHeightCm, null) }
            val seatResults = arrayOfNulls<CrewSeatResult>(n)
            val groupResults = groups.mapIndexed { gi, g ->
                val far = g.far
                val rr = results[g.refSeat]
                // the reference of the group: stroke markers and reliability of the rearmost seat of the group (with sculling the stroke seat)
                val cycles = rr.cycles.map { calibrateCycle(it, cal) }
                // gaps: a stroke in which a seat was tracked in less than 90% of the frames gets "no statement" for that seat
                fun coveredBy(r: AnalysisResult): List<Boolean> = cycles.map { c ->
                    val fs = r.raw.frames.filter { it.timeSec >= c.catchSec - 0.5 && it.timeSec <= c.nextCatchSec }
                    fs.isNotEmpty() && fs.count { it.persons.isNotEmpty() } >= 0.9 * fs.size
                }
                val cover = g.seats.associateWith { coveredBy(results[it]) }
                val refRel = cycles.indices.map { rr.assessed?.profiles?.getOrNull(it)?.quality?.reliable == true && cover.getValue(g.refSeat)[it] }
                val rt = rr.track
                val refSig = if (rt != null) seatSignals(rr.frames, rt.personIndex, rt.side, dir, w, h, mv, boat) else null
                // offsets per seat (position in the group) and stroke for the crew mean of the group (the reference is 0 in a reliable stroke)
                val offs = HashMap<String, List<MutableList<Double?>>>()
                for (key in listOf("catch", "finish", "catchTurn", "finishTurn")) offs[key] = List(g.seats.size) { MutableList<Double?>(cycles.size) { null } }
                g.seats.forEachIndexed { pos, k ->
                    val r = results[k]
                    val frac = r.raw.frames.count { it.persons.isNotEmpty() }.toDouble() / maxOf(1, r.raw.frames.size)
                    val spm = r.strokeList.map { it.spmRobust }.filter { !it.isNaN() }.let { if (it.isEmpty()) null else it.sum() / it.size }
                    // cannot be assessed from this side: no handle, segment, O-diagram and web outcomes
                    val kPlacement = if (far) null else handleTiming(r, "placementMs")
                    val kExtraction = if (far) null else handleTiming(r, "extractionMs")
                    val kDerived = if (far) null else derived[k]
                    if (k == g.refSeat || refSig == null || r.track == null) {
                        if (k == g.refSeat) for (key in offs.keys) cycles.indices.forEach { i -> if (refRel[i]) offs.getValue(key)[pos][i] = 0.0 }
                        seatResults[k] = CrewSeatResult(
                            k, r, refSig?.takeIf { k == g.refSeat } ?: seatSignals(r.frames, 0, r.track?.side ?: nl.roeicoach.core.Side.Right, 1, w, h, mv, null), emptyList(), null, null, spm, frac, cover.getValue(k), raw.vetoed[k],
                            kPlacement, kExtraction, kDerived, sides[k], far, gi,
                        )
                        return@forEachIndexed
                    }
                    val sig = seatSignals(r.frames, r.track.personIndex, r.track.side, dir, w, h, mv, boat)
                    val seatCycles = r.cycles.map { calibrateCycle(it, cal) }
                    val pair = pairStrokes(cycles, seatCycles)
                    val rows = cycles.mapIndexed { i, cy ->
                        // on the far side (the whole group): the wrist is not counted in the timing, hip and trunk are
                        val t = crewGroupTiming(refSig, sig, cy, far)
                        val j = pair[i]
                        val seatRel = j != null && cover.getValue(k)[i] && r.assessed?.profiles?.getOrNull(j)?.quality?.reliable == true
                        CrewStroke(
                            j, t, crewStrokeMetrics(refSig, sig, t), seatRel,
                            crewStatement(CrewStatementInput(t.catch.lagSec?.times(1000), refRel[i] && j != null && cover.getValue(k)[i])),
                            crewStatement(CrewStatementInput(t.finish.lagSec?.times(1000), refRel[i] && j != null && cover.getValue(k)[i])),
                        )
                    }
                    // session: only strokes with a reliable reference stroke, a partner and a measurement; far side: at most "possible"
                    fun session(sel: (CrewStroke) -> Double?, turn: (CrewStroke) -> Double?): CrewSessionSummary {
                        val ok = rows.filterIndexed { i, s -> refRel[i] && s.paired != null && cover.getValue(k)[i] && sel(s) != null }
                        return crewGroupSummary(ok.map { sel(it)!! * 1000 }, ok.mapNotNull { turn(it)?.times(1000) }, far)
                    }
                    rows.forEachIndexed { i, st ->
                        val usable = refRel[i] && st.paired != null && cover.getValue(k)[i]
                        if (usable) {
                            offs.getValue("catch")[pos][i] = st.timing.catch.lagSec?.times(1000)
                            offs.getValue("finish")[pos][i] = st.timing.finish.lagSec?.times(1000)
                            offs.getValue("catchTurn")[pos][i] = st.timing.catch.turnSec?.times(1000)
                            offs.getValue("finishTurn")[pos][i] = st.timing.finish.turnSec?.times(1000)
                        }
                    }
                    // difference per segment: the own cycle profile of each seat (legs = hip relative to the own boat reference), on the common time axis; not on the far side
                    val segs = if (far) emptyList() else cycles.indices.map { i ->
                        val j = pair[i] ?: return@map null
                        val a = derived[g.refSeat].strokes.getOrNull(i)
                        val b = derived[k].strokes.getOrNull(j)
                        if (a == null || b == null || !a.reliable || !b.reliable || a.timing == null || b.timing == null || !cover.getValue(g.refSeat)[i] || !cover.getValue(k)[i]) null
                        else crewSegmentDiff(a.timing, a.calibrated.catchSec, b.timing, b.calibrated.catchSec)
                    }
                    val segSum = HashMap<String, CrewSessionSummary>()
                    if (!far) for (m in SegMetric.entries) for (sg in CREW_SEGMENTS) {
                        val v = segs.mapNotNull { d -> d?.let { (when (m) { SegMetric.DriveOnset -> it.driveOnset; SegMetric.DrivePeak -> it.drivePeak; SegMetric.RecoveryOnset -> it.recoveryOnset; SegMetric.RecoveryPeak -> it.recoveryPeak })[sg] } }
                        segSum[segKey(m, sg)] = crewSegmentSummary(v)
                    }
                    seatResults[k] = CrewSeatResult(
                        k, r, sig, rows,
                        session({ it.timing.catch.lagSec }, { it.timing.catch.turnSec }),
                        session({ it.timing.finish.lagSec }, { it.timing.finish.turnSec }),
                        spm, frac, cover.getValue(k), raw.vetoed[k], kPlacement, kExtraction,
                        kDerived, sides[k], far, gi, segs, segSum,
                    )
                }
                CrewGroupResult(g, cycles, refRel).also { it.offsets = offs.mapValues { e -> e.value.map { l -> l.toList() } } }
            }
            return CrewResult(fileName, seatResults.map { it!! }, groupResults, measured, raw.direction)
        }
    }
}
