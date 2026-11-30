package nl.roeicoach.data

import android.content.Context
import android.graphics.Bitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import nl.roeicoach.BuildConfig
import nl.roeicoach.analysis.AnalysisResult
import nl.roeicoach.analysis.VideoAnalyzer
import nl.roeicoach.core.AnalysisMode
import nl.roeicoach.core.KPI_IDS
import nl.roeicoach.core.Kpis
import nl.roeicoach.core.SegmentName
import nl.roeicoach.core.StrokeMethod
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Een heropende sessie: de rij uit de database, het opnieuw opgebouwde analyseresultaat en de afgeleide kentallen. */
class OpenedSession(val entity: SessionEntity, val result: AnalysisResult, val derived: SessionDerived)

/** Instellingen van de analyse die nodig zijn om de rekenkern bij het heropenen op dezelfde manier te draaien. */
class SessionSettings(val method: StrokeMethod, val mode: AnalysisMode, val delegate: String, val hullTracking: Boolean) {
    fun toJson(): String = JSONObject().put("method", method.id).put("mode", mode.name.lowercase()).put("delegate", delegate).put("hullTracking", hullTracking).toString()

    companion object {
        fun fromJson(s: String): SessionSettings {
            val o = JSONObject(s)
            return SessionSettings(
                StrokeMethod.entries.firstOrNull { it.id == o.optString("method") } ?: VideoAnalyzer.PARAMS.strokes.method,
                if (o.optString("mode") == "offline") AnalysisMode.Offline else AnalysisMode.Live,
                o.optString("delegate", "CPU"), o.optBoolean("hullTracking", true),
            )
        }
    }
}

/**
 * Bewaart en opent sessies: de database (Room) voor de samenvatting en de kerngegevens per haal, en per sessie een map met het ruwe per-frame-bestand
 * ([RawStore]) en een miniatuur. Een sessie verwijderen haalt de rij en de map weg; de video zelf blijft staan.
 */
class SessionStore(context: Context, private val db: AppDatabase = AppDatabase.get(context), root: File = File(context.filesDir, "sessions")) {
    private val dir = root.also { it.mkdirs() }
    private val dao get() = db.sessions()

    fun observe(): Flow<List<SessionEntity>> = dao.observeSessions()
    suspend fun list(): List<SessionEntity> = dao.sessions()

    fun fileOf(entity: SessionEntity): File = File(dir, entity.rawFile)
    fun thumbOf(entity: SessionEntity): File? = entity.thumbFile?.let { File(dir, it) }?.takeIf { it.exists() }

    /** Bewaart de analyse als sessie en geeft het id. `startSec` is het tijdstip in de video waar de analyse begon, `thumb` een optioneel voorbeeldbeeld. */
    suspend fun save(
        result: AnalysisResult, videoUri: String, source: String, settings: SessionSettings, thumb: Bitmap? = null, name: String? = null, riderHeightCm: Int? = null,
    ): Long = withContext(Dispatchers.IO) {
        val sub = UUID.randomUUID().toString()
        val rawRel = "$sub/raw.json.gz"
        RawStore.write(File(dir, rawRel), RawBundle(result.raw, result.gps))
        var thumbRel: String? = null
        if (thumb != null) {
            thumbRel = "$sub/thumb.jpg"
            File(dir, thumbRel).outputStream().use { thumb.compress(Bitmap.CompressFormat.JPEG, 80, it) }
        }
        val d = SessionAnalytics.derive(result, riderHeightCm, null)
        val raw = result.raw
        val roi = raw.initialRoi
        val foot = raw.footTapPx
        val footMode = if (foot == null) "none" else if (raw.footAuto) "auto" else "tap"
        val s = SessionEntity(
            createdAt = System.currentTimeMillis(), source = source, videoUri = videoUri, videoName = result.fileName, name = name, riderHeightCm = riderHeightCm,
            videoWidth = result.video.width, videoHeight = result.video.height, videoRotation = result.video.rotation, durationSec = result.video.durationSec, fps = result.fps,
            roiX = roi.x, roiY = roi.y, roiW = roi.w, roiH = roi.h, startSec = raw.startSec, footMode = footMode, footTapX = foot?.x, footTapY = foot?.y,
            settingsJson = settings.toJson(), appVersion = BuildConfig.VERSION_NAME, analysisVersion = SessionAnalytics.VERSION, rawFile = rawRel, thumbFile = thumbRel,
            strokeCount = d.strokes.size, reliableCount = d.reliableCount, meanSpm = d.meanSpm, spmStd = d.spmStd, hasGps = result.gps.isNotEmpty(),
            torsoPx = d.quality?.torsoPx,
            kpiMeanJson = d.kpiMean?.let { SessionJson.kpis(it) }, kpiSpreadJson = d.kpiSpread?.let { SessionJson.kpis(it) }, odiagramJson = d.odiagram?.let { SessionJson.odiagram(it) },
        )
        dao.saveSession(s, d.strokes.map { strokeEntity(it) })
    }

    private fun strokeEntity(x: StrokeDerived): StrokeEntity = StrokeEntity(
        sessionId = 0, idx = x.index, catchSec = x.cycle.catchSec, finishSec = x.cycle.finishSec, nextCatchSec = x.cycle.nextCatchSec, spm = x.spm,
        reliable = x.reliable, reasons = x.reasons.joinToString(","), boatSource = x.boatSource,
        driveOrder = x.timing?.drive?.id, recoveryOrder = x.timing?.recovery?.id, orderStatement = x.timing?.statement?.id,
        sequenceJson = x.timing?.let { SessionJson.sequence(it) },
        profileJson = x.profile?.let { SessionJson.profile(it) },
        kpiJson = x.kpi?.takeIf { it.valid }?.let { SessionJson.kpis(it.kpis) },
        kneeCatchDeg = x.kneeCatchDeg, kneeFinishDeg = x.kneeFinishDeg, trunkCatchDeg = x.trunkCatchDeg, trunkFinishDeg = x.trunkFinishDeg,
        slideT = x.slideT, gpsSpeedMps = x.gpsSpeedMps, gpsSplitSec = x.gpsSplitSec,
    )

    /** Heropent een sessie: leest het ruwe bestand en draait alleen de rekenkern (geen beeldverwerking). */
    suspend fun open(id: Long): OpenedSession? = withContext(Dispatchers.Default) {
        val e = dao.session(id) ?: return@withContext null
        val bundle = RawStore.read(fileOf(e))
        val st = SessionSettings.fromJson(e.settingsJson)
        val params = VideoAnalyzer.PARAMS.copy(strokes = VideoAnalyzer.PARAMS.strokes.copy(method = st.method))
        var r = AnalysisResult.compute(e.videoName, bundle.raw, params, st.mode)
        if (bundle.gps.isNotEmpty()) r = r.withGps(bundle.gps)
        OpenedSession(e, r, SessionAnalytics.derive(r, e.riderHeightCm, SessionJson.selectionFrom(e.selectionJson)))
    }

    suspend fun strokes(id: Long): List<StrokeEntity> = dao.strokes(id)
    suspend fun session(id: Long): SessionEntity? = dao.session(id)
    suspend fun rename(id: Long, name: String?) = dao.rename(id, name?.trim()?.ifEmpty { null })

    /** Bewaart de keuze van de coach voor het gemiddelde (null = automatisch) en werkt de samenvatting voor het vergelijken van sessies bij. */
    suspend fun setSelection(id: Long, manual: List<Int>?, d: SessionDerived) = dao.setSelection(
        id, manual?.let { SessionJson.selection(it) }, d.kpiMean?.let { SessionJson.kpis(it) }, d.kpiSpread?.let { SessionJson.kpis(it) }, d.odiagram?.let { SessionJson.odiagram(it) },
    )
    suspend fun setRiderHeight(id: Long, cm: Int?) = dao.setRiderHeight(id, cm)

    /** Verwijdert de sessie uit de app (rij, ruwe bestand, miniatuur). De video zelf blijft staan. */
    suspend fun delete(id: Long) = withContext(Dispatchers.IO) {
        val e = dao.session(id)
        dao.delete(id)
        if (e != null) File(dir, e.rawFile).parentFile?.takeIf { it.parentFile == dir }?.deleteRecursively()
    }

    suspend fun count(): Int = dao.count()
}

/** JSON-codering van de kentallen, het O-diagram, het segmentprofiel en de volgorde-timing in de database. */
object SessionJson {
    private fun num(x: Double?): Any = if (x == null || x.isNaN() || x.isInfinite()) JSONObject.NULL else Math.round(x * 1e6) / 1e6

    fun kpis(k: Kpis): String = JSONObject().also { o -> for (id in KPI_IDS) k[id]?.let { o.put(id, num(it)) } }.toString()

    fun selection(l: List<Int>): String = JSONArray().also { a -> l.forEach { a.put(it) } }.toString()
    fun selectionFrom(s: String?): List<Int>? = s?.let { runCatching { JSONArray(it).let { a -> List(a.length()) { i -> a.getInt(i) } } }.getOrNull() }

    fun kpisFrom(s: String?): Kpis? {
        if (s == null) return null
        val o = JSONObject(s)
        return KPI_IDS.associateWith { if (o.has(it) && !o.isNull(it)) o.getDouble(it) else null }
    }

    private fun curve(c: List<Double?>) = JSONArray().also { a -> c.forEach { a.put(num(it)) } }
    private fun curveFrom(a: JSONArray): List<Double?> = List(a.length()) { if (a.isNull(it)) null else a.getDouble(it) }

    fun odiagram(o: nl.roeicoach.core.ODiagram): String {
        fun side(b: nl.roeicoach.core.ByPosition) = JSONObject().put("handle", curve(b.handle)).put("legs", curve(b.legs)).put("trunk", curve(b.trunk)).put("arms", curve(b.arms))
        return JSONObject().put("drive", side(o.drive)).put("recovery", side(o.recovery)).toString()
    }

    fun odiagramFrom(s: String?): nl.roeicoach.core.ODiagram? {
        if (s == null) return null
        val o = JSONObject(s)
        fun side(j: JSONObject) = nl.roeicoach.core.ByPosition(curveFrom(j.getJSONArray("handle")), curveFrom(j.getJSONArray("legs")), curveFrom(j.getJSONArray("trunk")), curveFrom(j.getJSONArray("arms")))
        return nl.roeicoach.core.ODiagram(side(o.getJSONObject("drive")), side(o.getJSONObject("recovery")))
    }

    fun profile(p: List<List<Double?>>): String = JSONObject().put("legs", curve(p[0])).put("trunk", curve(p[1])).put("arms", curve(p[2])).toString()

    fun sequence(t: nl.roeicoach.core.SequenceTiming): String {
        fun seg(m: nl.roeicoach.core.SegmentMs) = JSONObject().also { o -> for (s in SegmentName.entries) o.put(s.id, num(m[s])) }
        fun findings(l: List<nl.roeicoach.core.SequenceFinding>) = JSONArray().also { a -> l.forEach { a.put(JSONObject().put("kind", it.kind.id).put("leadMs", num(it.leadMs))) } }
        return JSONObject().put("driveMs", num(t.driveMs)).put("recoveryMs", num(t.recoveryMs))
            .put("drivePeakMs", seg(t.drivePeakMs)).put("recoveryPeakMs", seg(t.recoveryPeakMs)).put("driveOnsetMs", seg(t.driveOnsetMs)).put("recoveryOnsetMs", seg(t.recoveryOnsetMs))
            .put("driveFindings", findings(t.driveFindings)).put("recoveryFindings", findings(t.recoveryFindings)).toString()
    }
}
