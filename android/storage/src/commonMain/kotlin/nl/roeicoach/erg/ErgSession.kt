package nl.roeicoach.erg

import nl.roeicoach.core.erg.ErgCapabilities
import nl.roeicoach.core.erg.ErgAnomaly
import nl.roeicoach.core.erg.ErgDeviceKind
import nl.roeicoach.core.erg.ErgStroke
import nl.roeicoach.core.erg.ErgSync
import nl.roeicoach.core.erg.ErgSyncMode
import nl.roeicoach.core.erg.ForceAxis
import nl.roeicoach.core.erg.ForceCurve
import nl.roeicoach.core.erg.ForceCurveFormat
import nl.roeicoach.core.erg.ForceUnit
import nl.roeicoach.core.erg.ForceUnitDecision
import nl.roeicoach.core.erg.PerStrokeSyncConfig
import nl.roeicoach.core.erg.PhoneVideoMap
import nl.roeicoach.core.erg.SyncQuality
import nl.roeicoach.data.ErgStrokeEntity
import nl.roeicoach.live.SidecarClock
import nl.roeicoach.json.JsonArr
import nl.roeicoach.json.JsonNull
import nl.roeicoach.json.JsonObj
import nl.roeicoach.json.javaRound
import nl.roeicoach.json.roundTo

/** Result of the erg analysis of one log: the strokes with their video time and the synchronisation. */
class ErgComputed(val rows: List<ErgStrokeRow>, val sync: ErgSyncInfo)

/**
 * Analysis of a raw erg log against the video: the log through the parsers again, then [ErgSync] with the video catches (the catch times of the session strokes) and the clock mapping from the sidecar.
 * Pure (no Android); deterministic. PM5 (and demo): EXACT; FTMS (and demo): PER_STROKE. The result is without manual shift. Can always be recomputed from the raw log.
 */
object ErgAnalysis {
    /** Version of this analysis; when it is raised, stored erg sessions are recomputed from the log on opening. */
    const val VERSION = 2

    fun modeOf(kind: ErgDeviceKind): ErgSyncMode = ErgCapabilities.of(kind).syncMode

    fun compute(log: ErgLogContent, kind: ErgDeviceKind, clock: SidecarClock?, videoCatches: List<Double>): ErgComputed {
        val proc = ErgProcessor(kind)
        val strokes = ArrayList<ErgStroke>()
        val samples = ArrayList<nl.roeicoach.core.erg.ErgSample>()
        fun take(ev: List<ErgEvent>) { for (e in ev) when (e) { is ErgEvent.Stroke -> strokes += e.stroke; is ErgEvent.Sample -> samples += e.sample; else -> {} } }
        for (p in log.packets) take(proc.feed(p))
        take(proc.flush(log.packets.lastOrNull()?.phoneNanos ?: 0L))
        val mode = modeOf(kind)
        val mapping = clock?.mapping()
        if (mapping == null || strokes.isEmpty()) return ErgComputed(strokes.map { ErgStrokeRow(it, null, null) }, ErgSyncInfo(mode, SyncQuality.NONE, 0.0, 0.0, 0.0, 0, null, null, null, false, null, mapping?.uncertaintyMs, clock?.timestampSource))
        val map: PhoneVideoMap = mapping.map
        if (mode == ErgSyncMode.EXACT) {
            val fit = ErgSync.fitClock(ErgSync.clockPairs(samples))
                ?: return ErgComputed(strokes.map { ErgStrokeRow(it, null, null) }, ErgSyncInfo(mode, SyncQuality.NONE, 0.0, 0.0, 0.0, 0, null, null, null, false, null, mapping.uncertaintyMs, clock.timestampSource))
            val r = ErgSync.syncExact(strokes, fit, map, videoCatches)
            val pairOf = r.pairs.associate { it.ergIndex to it.videoIndex }
            val rows = strokes.mapIndexed { i, s -> ErgStrokeRow(s, s.curveStartPmSec?.let { r.videoTimeOfPm(it) }, pairOf[i]) }
            return ErgComputed(rows, ErgSyncInfo(mode, r.quality, r.offsetSec, r.driftPpm, r.refVideoSec, r.matched, r.residualSpreadMs.takeIf { !it.isNaN() }, null, null, false, null, mapping.uncertaintyMs, clock.timestampSource))
        }
        val cfg = PerStrokeSyncConfig.forRateHz(ErgCapabilities.of(kind).updateRateHz)
        val r = ErgSync.syncPerStroke(strokes, map, videoCatches, 0.0, cfg)
        val pairOf = r.pairs.associate { it.ergIndex to it.videoIndex }
        val rows = strokes.mapIndexed { i, s -> ErgStrokeRow(s, r.videoTimeOfPhone(s.phoneSec), pairOf[i]) }
        return ErgComputed(rows, ErgSyncInfo(mode, r.quality, r.offsetSec, 0.0, 0.0, r.matched, r.residualSpreadMs.takeIf { !it.isNaN() }, r.precisionSec, r.shift, r.shiftIdentifiedByPriorOnly, r.rateMismatchPct, mapping.uncertaintyMs, clock.timestampSource))
    }
}

/** Where the ergometer data are at this moment of the video (pure function for the player). */
object ErgPlayerMap {
    enum class Phase { DRIVE, RECOVERY }

    /** `row` = index in the rows; `phase`/`driveFraction` only with EXACT (PM5): 0..1 through the drive, or RECOVERY without fraction. With FTMS only `row`. */
    class Pos(val row: Int, val phase: Phase?, val driveFraction: Double?)

    /**
     * Video time -> stroke and position. `manualMs` shifts the ergometer data (plus = later in the video). Rows without `videoStartSec` do not take part. Before the first stroke or well after the last
     * (more than a stroke period) there is nothing: null.
     */
    fun at(rows: List<ErgStrokeRow>, mode: ErgSyncMode, videoSec: Double, manualMs: Double): Pos? {
        val shift = manualMs / 1000.0
        var best = -1
        for (i in rows.indices) {
            val s = rows[i].videoStartSec ?: continue
            if (s + shift <= videoSec) best = i else break
        }
        if (best < 0) return null
        val start = rows[best].videoStartSec!! + shift
        val nextStart = (best + 1 until rows.size).firstNotNullOfOrNull { rows[it].videoStartSec }?.plus(shift)
        val st = rows[best].stroke
        val period = nextStart?.minus(start) ?: ((st.driveTimeSec ?: 0.8) + (st.recoveryTimeSec ?: 1.5)).coerceAtLeast(1.0)
        if (videoSec > start + period + (if (nextStart == null) 0.0 else 0.0)) return null
        if (mode != ErgSyncMode.EXACT) return Pos(best, null, null)
        val drive = st.driveTimeSec ?: return Pos(best, null, null)
        val t = videoSec - start
        return if (t < drive && drive > 0) Pos(best, Phase.DRIVE, (t / drive).coerceIn(0.0, 1.0)) else Pos(best, Phase.RECOVERY, null)
    }
}

/** JSON encoding of the erg data in the database. */
object ErgJson {
    private fun num(x: Double?): Any = if (x == null || x.isNaN() || x.isInfinite()) JsonNull else roundTo(x, 6)

    fun syncToJson(i: ErgSyncInfo, clock: SidecarClock?): String = JsonObj()
        .put("mode", i.mode.name).put("quality", i.quality.name).put("offsetSec", num(i.offsetSec)).put("driftPpm", num(i.driftPpm)).put("refVideoSec", num(i.refVideoSec))
        .put("matched", i.matched).put("spreadMs", num(i.spreadMs)).put("precisionSec", num(i.precisionSec)).put("shift", i.shift ?: JsonNull).put("priorOnly", i.priorOnly)
        .put("rateMismatchPct", num(i.rateMismatchPct)).put("clockUncertaintyMs", num(i.clockUncertaintyMs)).put("clockSource", i.clockSource ?: JsonNull)
        .put("clock", clock?.let { JsonObj().put("frame0CameraNs", it.frame0CameraNs).put("timestampSource", it.timestampSource).put("refElapsedRealtimeNs", it.refElapsedRealtimeNs).put("refNanoTimeNs", it.refNanoTimeNs) } ?: JsonNull)
        .toString()

    private fun JsonObj.dbl(k: String): Double? = if (has(k) && !isNull(k)) getDouble(k) else null

    fun syncFromJson(s: String): ErgSyncInfo {
        val o = JsonObj(s)
        return ErgSyncInfo(
            ErgSyncMode.valueOf(o.getString("mode")), SyncQuality.valueOf(o.getString("quality")), o.optDouble("offsetSec", 0.0), o.optDouble("driftPpm", 0.0), o.optDouble("refVideoSec", 0.0),
            o.optInt("matched", 0), o.dbl("spreadMs"), o.dbl("precisionSec"), if (o.has("shift") && !o.isNull("shift")) o.getInt("shift") else null, o.optBoolean("priorOnly"),
            o.dbl("rateMismatchPct"), o.dbl("clockUncertaintyMs"), if (o.isNull("clockSource")) null else o.optString("clockSource"),
        )
    }

    /** The clock data of the sidecar, stored with the session so that the analysis can be rerun without the sidecar. */
    fun clockFromJson(s: String?): SidecarClock? {
        if (s == null) return null
        val c = JsonObj(s).optJSONObject("clock") ?: return null
        return SidecarClock(c.getLong("frame0CameraNs"), c.getString("timestampSource"), c.getLong("refElapsedRealtimeNs"), c.getLong("refNanoTimeNs"))
    }

    fun curveToJson(c: ForceCurve): String = JsonObj()
        .put("u", c.unit.unit.name).put("ok", c.unit.confident).put("r", num(c.unit.ratioToPeak)).put("x", c.xKind.name).put("s", num(c.spacing)).put("fmt", c.format.name)
        .put("f", JsonArr().also { a -> c.forcesN.forEach { a.put(javaRound(it * 10) / 10.0) } }).toString()

    fun curveFromJson(s: String): ForceCurve {
        val o = JsonObj(s)
        val f = o.getJSONArray("f")
        return ForceCurve(
            List(f.length()) { f.getDouble(it) }, ForceAxis.valueOf(o.getString("x")), o.dbl("s"), ForceCurveFormat.valueOf(o.getString("fmt")),
            ForceUnitDecision(ForceUnit.valueOf(o.getString("u")), o.getBoolean("ok"), o.dbl("r")),
        )
    }

    fun toEntity(idx: Int, r: ErgStrokeRow): ErgStrokeEntity {
        val s = r.stroke
        return ErgStrokeEntity(
            sessionId = 0, idx = idx, strokeCount = s.strokeCount, phoneNanos = s.phoneNanos, pmTimeSec = s.pmTimeSec, driveTimeSec = s.driveTimeSec, recoveryTimeSec = s.recoveryTimeSec,
            driveLengthM = s.driveLengthM, strokeDistanceM = s.strokeDistanceM, peakForceN = s.peakForceN, avgForceN = s.avgForceN, workJ = s.workJ, powerW = s.powerW, splitSec500 = s.splitSec500,
            spm = s.spm, heartRate = s.heartRate, dragFactor = s.dragFactor, anomalies = s.anomalies.joinToString(",") { it.name }, videoStartSec = r.videoStartSec, videoStrokeIdx = r.videoIndex,
            curveJson = s.forceCurve?.let { curveToJson(it) },
        )
    }

    fun fromEntity(e: ErgStrokeEntity): ErgStrokeRow = ErgStrokeRow(
        ErgStroke(
            phoneNanos = e.phoneNanos, strokeCount = e.strokeCount, pmTimeSec = e.pmTimeSec, driveTimeSec = e.driveTimeSec, recoveryTimeSec = e.recoveryTimeSec, driveLengthM = e.driveLengthM,
            strokeDistanceM = e.strokeDistanceM, peakForceN = e.peakForceN, avgForceN = e.avgForceN, workJ = e.workJ, powerW = e.powerW, splitSec500 = e.splitSec500, spm = e.spm,
            heartRate = e.heartRate, dragFactor = e.dragFactor, forceCurve = e.curveJson?.let { curveFromJson(it) },
            anomalies = e.anomalies.split(',').filter { it.isNotEmpty() }.mapNotNull { n -> ErgAnomaly.entries.firstOrNull { it.name == n } }.toSet(),
        ),
        e.videoStartSec, e.videoStrokeIdx,
    )
}

/** File names of the erg data in the session folder. */
object ErgSessionFiles { const val RAW_NAME = "erg-raw.jsonl.gz" }
