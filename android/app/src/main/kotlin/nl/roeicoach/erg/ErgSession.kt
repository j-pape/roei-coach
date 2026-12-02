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
import org.json.JSONArray
import org.json.JSONObject

/**
 * Een haal van de ergometer met zijn plek in de video: `videoStartSec` = begin van de haal in videotijd met de gevonden verschuiving en drift (dus bij PM5 het begin van de curve uitgelijnd op
 * de video-inpik) maar zonder de handmatige schuif; `videoIndex` = gekoppelde video-haal (index in de sessiehalen).
 */
class ErgStrokeRow(val stroke: ErgStroke, val videoStartSec: Double?, val videoIndex: Int?)

/** De berekende synchronisatie (zonder de handmatige schuif, die staat per sessie apart). Velden die bij de methode niet bestaan zijn null. */
class ErgSyncInfo(
    val mode: ErgSyncMode,
    val quality: SyncQuality,
    /** Extra verschuiving (s) bovenop de klokmapping, op `refVideoSec`; en de drift (ppm) erna. */
    val offsetSec: Double,
    val driftPpm: Double,
    val refVideoSec: Double,
    val matched: Int,
    val spreadMs: Double?,
    /** PER_STROKE: gestelde precisie (s), haalverschuiving, "alleen op de klok gekozen" en tempo-afwijking (%). */
    val precisionSec: Double?,
    val shift: Int?,
    val priorOnly: Boolean,
    val rateMismatchPct: Double?,
    /** Onzekerheid van de klokmapping camera -> telefoon (ms) en de bron ("REALTIME" of "UNKNOWN"); null zonder klokgegevens. */
    val clockUncertaintyMs: Double?,
    val clockSource: String?,
)

/** Alles van de ergometer bij een heropende sessie ([nl.roeicoach.analysis.AnalysisResult.withErg]). */
class ErgSessionData(
    val sessionId: Long,
    val kind: ErgDeviceKind,
    val deviceName: String,
    val firmware: String?,
    val sync: ErgSyncInfo,
    val rows: List<ErgStrokeRow>,
    /** Handmatige schuif in ms: plus = de ergometerdata komt later in de video. */
    val manualOffsetMs: Double,
    /** Gecombineerde analyse met de video (stap E): bevindingen, gemiddelde curve; bij het openen berekend uit de rijen en de videoanalyse (null zolang niet berekend). */
    val combined: nl.roeicoach.core.erg.ErgCombinedResult? = null,
) {
    fun withCombined(c: nl.roeicoach.core.erg.ErgCombinedResult?) = ErgSessionData(sessionId, kind, deviceName, firmware, sync, rows, manualOffsetMs, c)
    val isDemo: Boolean get() = kind == ErgDeviceKind.DEMO_PM5 || kind == ErgDeviceKind.DEMO_WATERROWER
    val hasCurves: Boolean get() = rows.any { it.stroke.forceCurve != null }
}

/** Uitkomst van de erg-analyse van één log: de halen met hun videotijd en de synchronisatie. */
class ErgComputed(val rows: List<ErgStrokeRow>, val sync: ErgSyncInfo)

/**
 * Analyse van een ruw erg-log tegen de video: het log opnieuw door de parsers, dan [ErgSync] met de video-inpikken (de catch-tijden van de sessiehalen) en de klokmapping uit het zijspoor.
 * Puur (geen Android); deterministisch. PM5 (en demo): EXACT; FTMS (en demo): PER_STROKE. Het resultaat is zonder handmatige schuif. Altijd opnieuw te berekenen uit het ruwe log.
 */
object ErgAnalysis {
    /** Versie van deze analyse; bij ophogen worden bewaarde erg-sessies bij het openen opnieuw berekend uit het log. */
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

/** Waar de ergometerdata op dit moment van de video staan (pure functie voor de speler). */
object ErgPlayerMap {
    enum class Phase { DRIVE, RECOVERY }

    /** `row` = index in de rijen; `phase`/`driveFraction` alleen bij EXACT (PM5): 0..1 door de drive, of RECOVERY zonder fractie. Bij FTMS alleen `row`. */
    class Pos(val row: Int, val phase: Phase?, val driveFraction: Double?)

    /**
     * Videotijd -> haal en positie. `manualMs` verschuift de ergometerdata (plus = later in de video). Rijen zonder `videoStartSec` doen niet mee. Voor de eerste haal of ruim na de laatste
     * (meer dan een haalperiode) is er niets: null.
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

/** JSON-codering van de erg-gegevens in de database. */
object ErgJson {
    private fun num(x: Double?): Any = if (x == null || x.isNaN() || x.isInfinite()) JSONObject.NULL else Math.round(x * 1e6) / 1e6

    fun syncToJson(i: ErgSyncInfo, clock: SidecarClock?): String = JSONObject()
        .put("mode", i.mode.name).put("quality", i.quality.name).put("offsetSec", num(i.offsetSec)).put("driftPpm", num(i.driftPpm)).put("refVideoSec", num(i.refVideoSec))
        .put("matched", i.matched).put("spreadMs", num(i.spreadMs)).put("precisionSec", num(i.precisionSec)).put("shift", i.shift ?: JSONObject.NULL).put("priorOnly", i.priorOnly)
        .put("rateMismatchPct", num(i.rateMismatchPct)).put("clockUncertaintyMs", num(i.clockUncertaintyMs)).put("clockSource", i.clockSource ?: JSONObject.NULL)
        .put("clock", clock?.let { JSONObject().put("frame0CameraNs", it.frame0CameraNs).put("timestampSource", it.timestampSource).put("refElapsedRealtimeNs", it.refElapsedRealtimeNs).put("refNanoTimeNs", it.refNanoTimeNs) } ?: JSONObject.NULL)
        .toString()

    private fun JSONObject.dbl(k: String): Double? = if (has(k) && !isNull(k)) getDouble(k) else null

    fun syncFromJson(s: String): ErgSyncInfo {
        val o = JSONObject(s)
        return ErgSyncInfo(
            ErgSyncMode.valueOf(o.getString("mode")), SyncQuality.valueOf(o.getString("quality")), o.optDouble("offsetSec", 0.0), o.optDouble("driftPpm", 0.0), o.optDouble("refVideoSec", 0.0),
            o.optInt("matched", 0), o.dbl("spreadMs"), o.dbl("precisionSec"), if (o.has("shift") && !o.isNull("shift")) o.getInt("shift") else null, o.optBoolean("priorOnly"),
            o.dbl("rateMismatchPct"), o.dbl("clockUncertaintyMs"), if (o.isNull("clockSource")) null else o.optString("clockSource"),
        )
    }

    /** De klokgegevens van het zijspoor, bewaard bij de sessie zodat de analyse opnieuw te draaien is zonder het zijspoor. */
    fun clockFromJson(s: String?): SidecarClock? {
        if (s == null) return null
        val c = JSONObject(s).optJSONObject("clock") ?: return null
        return SidecarClock(c.getLong("frame0CameraNs"), c.getString("timestampSource"), c.getLong("refElapsedRealtimeNs"), c.getLong("refNanoTimeNs"))
    }

    fun curveToJson(c: ForceCurve): String = JSONObject()
        .put("u", c.unit.unit.name).put("ok", c.unit.confident).put("r", num(c.unit.ratioToPeak)).put("x", c.xKind.name).put("s", num(c.spacing)).put("fmt", c.format.name)
        .put("f", JSONArray().also { a -> c.forcesN.forEach { a.put(Math.round(it * 10) / 10.0) } }).toString()

    fun curveFromJson(s: String): ForceCurve {
        val o = JSONObject(s)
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

/** Bestandsnamen van de erg-gegevens in de sessiemap. */
object ErgSessionFiles { const val RAW_NAME = "erg-raw.jsonl.gz" }
