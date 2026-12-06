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
import nl.roeicoach.core.erg.ErgDeviceKind
import nl.roeicoach.erg.ErgAnalysis
import nl.roeicoach.erg.ErgFindingsBuilder
import nl.roeicoach.erg.ErgJson
import nl.roeicoach.erg.ErgLog
import nl.roeicoach.erg.ErgSessionData
import nl.roeicoach.erg.ErgSessionFiles
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Een heropende sessie: de rij uit de database, het opnieuw opgebouwde analyseresultaat en de afgeleide kentallen. */
class OpenedSession(val entity: SessionEntity, val result: AnalysisResult, val derived: SessionDerived)

/** Een heropende ploegsessie: de sessie van de slag, de plaatsen en de ploeguitkomst. */
class OpenedCrew(val entity: SessionEntity, val seats: List<SeatEntity>, val crew: nl.roeicoach.analysis.CrewResult)

/** Naam van een plaats: slag, boeg (laatste) en de tussenliggende op nummer. */
fun seatLabel(k: Int, n: Int): String = when {
    k == 0 -> "slag"
    k == n - 1 -> "boeg"
    else -> "${n - k}"
}

/** Instellingen van de analyse die nodig zijn om de rekenkern bij het heropenen op dezelfde manier te draaien. */
class SessionSettings(
    val method: StrokeMethod, val mode: AnalysisMode, val delegate: String, val hullTracking: Boolean,
    /** Waar catch en finish op liggen; wordt per sessie bewaard zodat heropenen nooit stilzwijgend van definitie wisselt. Sessies van voor 0.8.0 hebben het veld niet: handextrema. */
    val events: nl.roeicoach.core.EventDefinition = nl.roeicoach.core.EventDefinition.HAND_EXTREMA,
) {
    fun toJson(): String = JSONObject().put("method", method.id).put("mode", mode.name.lowercase()).put("delegate", delegate).put("hullTracking", hullTracking).put("events", events.id).toString()

    companion object {
        fun fromJson(s: String): SessionSettings {
            val o = JSONObject(s)
            return SessionSettings(
                StrokeMethod.entries.firstOrNull { it.id == o.optString("method") } ?: VideoAnalyzer.PARAMS.strokes.method,
                if (o.optString("mode") == "offline") AnalysisMode.Offline else AnalysisMode.Live,
                o.optString("delegate", "CPU"), o.optBoolean("hullTracking", true),
                nl.roeicoach.core.EventDefinition.entries.firstOrNull { it.id == o.optString("events") } ?: nl.roeicoach.core.EventDefinition.HAND_EXTREMA,
            )
        }
    }
}

/**
 * Bewaart en opent sessies: de database (Room) voor de samenvatting en de kerngegevens per haal, en per sessie een map met het ruwe per-frame-bestand
 * ([RawStore]) en een miniatuur. Een sessie verwijderen haalt de rij en de map weg; de video zelf blijft staan.
 */
class SessionStore(
    context: Context, private val db: AppDatabase = AppDatabase.get(context), root: File = File(context.filesDir, "sessions"),
    /** Map met de zijsporen en erg-logs van de live-opnames (`<naam>.roei.json`, `<naam>.erg-raw.jsonl.gz`); die gaan bij het verwijderen van een live-sessie mee. */
    private val sidecarDir: File? = context.getExternalFilesDir(null)?.let { File(it, "sidecars") },
) {
    private val dir = root.also { it.mkdirs() }
    private val dao get() = db.sessions()

    fun observe(): Flow<List<SessionEntity>> = dao.observeSessions()
    suspend fun list(): List<SessionEntity> = dao.sessions()

    fun fileOf(entity: SessionEntity): File = File(dir, entity.rawFile)
    fun thumbOf(entity: SessionEntity): File? = entity.thumbFile?.let { File(dir, it) }?.takeIf { it.exists() }

    /** Bewaart de analyse als sessie en geeft het id. `startSec` is het tijdstip in de video waar de analyse begon, `thumb` een optioneel voorbeeldbeeld. */
    suspend fun save(
        result: AnalysisResult, videoUri: String, source: String, settings: SessionSettings, thumb: Bitmap? = null, name: String? = null, riderHeightCm: Int? = null,
        /** Ploegsessie: de ruwe uitkomst van alle plaatsen (`result` is de slag) en de bootsoort. */
        crewRaw: nl.roeicoach.analysis.CrewRaw? = null, boatType: String? = null, oar: List<nl.roeicoach.core.OarSide> = emptyList(),
        /** [ANALYSIS_PENDING] voor een live-opname die nog met het zware model geanalyseerd moet worden. */
        analysisState: String = ANALYSIS_DONE,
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
            boatType = boatType, analysisState = analysisState,
        )
        if (crewRaw == null) return@withContext dao.saveSession(s, d.strokes.map { strokeEntity(it) })
        // ploeg: een ruw bestand per plaats (de slag deelt dat van de sessie)
        val n = crewRaw.seats.size
        val seats = crewRaw.seats.mapIndexed { k, r ->
            var rel = ""
            if (k > 0) { rel = "$sub/seat$k.json.gz"; RawStore.write(File(dir, rel), RawBundle(r, emptyList())) }
            SeatEntity(
                sessionId = 0, seat = k, label = seatLabel(k, n), rawFile = rel, direction = crewRaw.direction, vetoed = crewRaw.vetoed[k], missing = crewRaw.missing[k],
                detectedFraction = r.detectedFrames.toDouble() / maxOf(1, r.frames.size), oarSide = (oar.getOrNull(k) ?: nl.roeicoach.core.OarSide.None).id,
            )
        }
        dao.saveCrewSession(s, d.strokes.map { strokeEntity(it) }, seats)
    }

    /**
     * Vervangt het resultaat van een bestaande sessie door een nieuwe analyse (de zware analyse achteraf van een live-opname): het ruwe bestand, de samenvatting en de halen worden
     * overschreven, de sessie wordt "geanalyseerd". Naam, lengte, miniatuur, bron en erg-gegevens blijven; bij een erg-sessie worden de erg-rijen en de synchronisatie opnieuw
     * berekend op de nieuwe video-inpikken. Geeft false als de sessie niet (meer) bestaat.
     */
    suspend fun replaceResult(id: Long, result: AnalysisResult, settings: SessionSettings): Boolean = withContext(Dispatchers.IO) {
        val old = dao.session(id) ?: return@withContext false
        RawStore.write(File(dir, old.rawFile), RawBundle(result.raw, result.gps))
        val d = SessionAnalytics.derive(result, old.riderHeightCm, null)
        val raw = result.raw
        val roi = raw.initialRoi
        val foot = raw.footTapPx
        val updated = old.copy(
            videoWidth = result.video.width, videoHeight = result.video.height, videoRotation = result.video.rotation, durationSec = result.video.durationSec, fps = result.fps,
            roiX = roi.x, roiY = roi.y, roiW = roi.w, roiH = roi.h, startSec = raw.startSec, footMode = if (foot == null) "none" else if (raw.footAuto) "auto" else "tap", footTapX = foot?.x, footTapY = foot?.y,
            settingsJson = settings.toJson(), appVersion = BuildConfig.VERSION_NAME, analysisVersion = SessionAnalytics.VERSION,
            strokeCount = d.strokes.size, reliableCount = d.reliableCount, meanSpm = d.meanSpm, spmStd = d.spmStd, hasGps = result.gps.isNotEmpty(), torsoPx = d.quality?.torsoPx,
            kpiMeanJson = d.kpiMean?.let { SessionJson.kpis(it) }, kpiSpreadJson = d.kpiSpread?.let { SessionJson.kpis(it) }, odiagramJson = d.odiagram?.let { SessionJson.odiagram(it) },
            selectionJson = null, analysisState = ANALYSIS_DONE,
        )
        dao.replaceAnalysis(updated, d.strokes.map { strokeEntity(it) })
        if (updated.ergFile != null) recomputeErg(id)
        true
    }

    /**
     * Bewaart een drone-analyse (bovenaanzicht, experimenteel) als sessie: de per-frame-metingen in `drone.json.gz` ([nl.roeicoach.drone.DroneStore]), de samenvatting
     * (halen, SPM) in de rij en `viewMode = bovenaanzicht`. Bij "onzeker" blijft de samenvatting leeg (geen halen, geen SPM): er worden geen cijfers getoond.
     */
    suspend fun saveDrone(o: nl.roeicoach.drone.DroneOutcome, videoUri: String, thumb: Bitmap? = null): Long = withContext(Dispatchers.IO) {
        val sub = UUID.randomUUID().toString()
        val rawRel = "$sub/${nl.roeicoach.drone.DroneStore.FILE}"
        nl.roeicoach.drone.DroneStore.write(File(dir, rawRel), o)
        var thumbRel: String? = null
        if (thumb != null) {
            thumbRel = "$sub/thumb.jpg"
            File(dir, thumbRel).outputStream().use { thumb.compress(Bitmap.CompressFormat.JPEG, 80, it) }
        }
        val res = o.result
        val ok = res.precheck.level == nl.roeicoach.core.drone.PrecheckLevel.OK
        val strokes = res.seats.firstOrNull()?.strokes ?: 0
        val settings = JSONObject().put("view", VIEW_TOP).put("preset", o.preset).put("precheck", res.precheck.level.name.lowercase()).put("reasons", JSONArray(res.precheck.reasons)).toString()
        val e = SessionEntity(
            createdAt = System.currentTimeMillis(), source = SessionRecorder.SOURCE_GALLERY, videoUri = videoUri, videoName = o.fileName,
            videoWidth = o.video.width, videoHeight = o.video.height, videoRotation = o.video.rotation, durationSec = o.video.durationSec, fps = res.fps,
            roiX = (o.tapU - 0.05).coerceIn(0.0, 0.9), roiY = (o.tapV - 0.05).coerceIn(0.0, 0.9), roiW = 0.1, roiH = 0.1, startSec = o.startSec, footMode = "none", footTapX = null, footTapY = null,
            settingsJson = settings, appVersion = BuildConfig.VERSION_NAME, analysisVersion = SessionAnalytics.VERSION, rawFile = rawRel, thumbFile = thumbRel,
            strokeCount = if (ok) strokes else 0, reliableCount = if (ok) strokes else 0, meanSpm = if (ok) res.spm else null, spmStd = null, hasGps = false, torsoPx = null,
            kpiMeanJson = null, kpiSpreadJson = null, odiagramJson = null, boatType = null, viewMode = VIEW_TOP,
        )
        dao.saveSession(e, emptyList())
    }

    /** Heropent een drone-sessie uit `drone.json.gz` (geen videodecodering). Null als het geen drone-sessie is. */
    suspend fun openDrone(id: Long): Pair<SessionEntity, nl.roeicoach.drone.DroneOutcome>? = withContext(Dispatchers.Default) {
        val e = dao.session(id) ?: return@withContext null
        if (e.viewMode != VIEW_TOP) return@withContext null
        e to nl.roeicoach.drone.DroneStore.read(fileOf(e))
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
        val params = VideoAnalyzer.PARAMS.copy(strokes = VideoAnalyzer.PARAMS.strokes.copy(method = st.method, eventDefinition = st.events))
        var r = AnalysisResult.compute(e.videoName, bundle.raw, params, st.mode)
        if (bundle.gps.isNotEmpty()) r = r.withGps(bundle.gps)
        // ergometer: bij een oudere versie van de erg-analyse eerst opnieuw berekenen uit het ruwe log
        var ent = e
        if (e.ergFile != null && e.ergAnalysisVersion < ErgAnalysis.VERSION) { recomputeErg(id); ent = dao.session(id) ?: e }
        val derived = SessionAnalytics.derive(r, ent.riderHeightCm, SessionJson.selectionFrom(ent.selectionJson))
        // gecombineerde analyse (stap E): bevindingen uit de erg-rijen en de videoanalyse; niet bewaard, altijd actueel
        loadErg(ent)?.let { erg -> r = r.withErg(erg.withCombined(runCatching { ErgFindingsBuilder.build(erg, derived) }.onFailure { android.util.Log.w("RoeiCoach", "erg-bevindingen mislukt", it) }.getOrNull())) }
        OpenedSession(ent, r, derived)
    }

    /** Heropent een ploegsessie: leest het ruwe bestand van elke plaats en draait alleen de rekenkern. Null als het geen ploegsessie is. */
    suspend fun openCrew(id: Long): OpenedCrew? = withContext(Dispatchers.Default) {
        val e = dao.session(id) ?: return@withContext null
        val seats = dao.seats(id)
        if (e.boatType == null || seats.isEmpty()) return@withContext null
        val raws = seats.map { se -> RawStore.read(File(dir, if (se.seat == 0 || se.rawFile.isEmpty()) e.rawFile else se.rawFile)).raw }
        val st = SessionSettings.fromJson(e.settingsJson)
        val params = VideoAnalyzer.PARAMS.copy(strokes = VideoAnalyzer.PARAMS.strokes.copy(method = st.method, eventDefinition = st.events))
        val craw = nl.roeicoach.analysis.CrewRaw(raws, IntArray(seats.size) { seats[it].vetoed }, IntArray(seats.size) { seats[it].missing }, seats[0].direction)
        OpenedCrew(e, seats, nl.roeicoach.analysis.CrewResult.compute(e.videoName, craw, params, st.mode, seats.map { nl.roeicoach.core.OarSide.of(it.oarSide) }, e.riderHeightCm))
    }

    // ---- ergometer (schema 6) ----

    fun ergFileOf(entity: SessionEntity): File? = entity.ergFile?.let { File(dir, it) }

    /** De erg-gegevens van een sessie uit de database (rijen en berekende synchronisatie); null zonder erg-opname of zonder leesbare gegevens. */
    suspend fun loadErg(e: SessionEntity): ErgSessionData? = withContext(Dispatchers.IO) {
        if (e.ergFile == null || e.ergKind == null || e.ergSyncJson == null) return@withContext null
        val kind = runCatching { ErgDeviceKind.valueOf(e.ergKind) }.getOrNull() ?: return@withContext null
        val rows = dao.ergStrokes(e.id).map { ErgJson.fromEntity(it) }
        ErgSessionData(e.id, kind, e.ergName ?: kind.name, e.ergFirmware, ErgJson.syncFromJson(e.ergSyncJson), rows, e.ergManualMs)
    }

    /**
     * Koppelt een erg-log aan een sessie: het log wordt naar de sessiemap verplaatst (`<map>/erg-raw.jsonl.gz`), de klokgegevens van het zijspoor gaan in de synchronisatie-JSON (zodat
     * herberekenen zonder zijspoor kan) en de analyse draait (halen, synchronisatie met de video-inpikken van de sessie).
     */
    suspend fun attachErg(id: Long, log: File, clock: nl.roeicoach.live.SidecarClock?, kind: ErgDeviceKind, deviceName: String, firmware: String?) = withContext(Dispatchers.IO) {
        val e = dao.session(id) ?: return@withContext
        val rel = File(File(e.rawFile).parent ?: "", ErgSessionFiles.RAW_NAME).path
        val target = File(dir, rel).also { it.parentFile?.mkdirs() }
        log.copyTo(target, overwrite = true)
        // eerst de sync-JSON met alleen de klok (de analyse vult hem aan); daarna rekenen
        dao.setErg(id, kind.name, deviceName, firmware, ErgAnalysis.modeOf(kind).name, JSONObject().put("clock", clockJson(clock)).toString(), rel, 0)
        recomputeErg(id)
        if (log.absolutePath != target.absolutePath) log.delete()
    }

    private fun clockJson(c: nl.roeicoach.live.SidecarClock?): Any = c?.let {
        JSONObject().put("frame0CameraNs", it.frame0CameraNs).put("timestampSource", it.timestampSource).put("refElapsedRealtimeNs", it.refElapsedRealtimeNs).put("refNanoTimeNs", it.refNanoTimeNs)
    } ?: JSONObject.NULL

    /** Rekent de erg-analyse van een sessie opnieuw uit het ruwe log (en de video-inpikken uit de bewaarde halen); de handmatige schuif blijft. Geeft false zonder log. */
    suspend fun recomputeErg(id: Long): Boolean = withContext(Dispatchers.IO) {
        val e = dao.session(id) ?: return@withContext false
        val file = ergFileOf(e)?.takeIf { it.exists() } ?: return@withContext false
        val kind = runCatching { ErgDeviceKind.valueOf(e.ergKind ?: "") }.getOrNull() ?: return@withContext false
        val log = ErgLog.read(file)
        val clock = ErgJson.clockFromJson(e.ergSyncJson)
        val catches = dao.strokes(id).map { it.catchSec }
        val c = ErgAnalysis.compute(log, kind, clock, catches)
        dao.replaceErg(id, c.rows.mapIndexed { i, r -> ErgJson.toEntity(i, r) }, c.sync.mode.name, ErgJson.syncToJson(c.sync, clock), ErgAnalysis.VERSION, e.ergKind, e.ergName, e.ergFirmware, e.ergFile)
        true
    }

    /** Bewaart de handmatige synchronisatieschuif (ms) van een sessie; de speler leest hem bij het openen. */
    suspend fun setErgManual(id: Long, ms: Double) = dao.setErgManual(id, ms)

    suspend fun seats(id: Long): List<SeatEntity> = dao.seats(id)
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
        if (e != null) {
            // de sessiemap (ruw bestand, miniatuur, erg-log)
            File(dir, e.rawFile).parentFile?.takeIf { it.parentFile == dir }?.deleteRecursively()
            // het zijspoor en de erg-log van een live-opname in de app-map; de kopieën in gedeelde opslag (Documents/Roei-coach, Movies/Roei-coach) blijven staan
            if (e.source == SessionRecorder.SOURCE_LIVE) sidecarDir?.let { sd ->
                val base = e.videoName.removeSuffix(".mp4")
                for (name in listOf("$base.roei.json", "$base.erg-raw.jsonl.gz")) File(sd, name).delete()
            }
        }
    }

    suspend fun count(): Int = dao.count()

    /** Verwijdert alle sessies uit de app (rijen, ruwe bestanden, miniaturen). De video's zelf blijven staan. */
    suspend fun deleteAll() { for (id in dao.allIds()) delete(id) }

    /** Bewaart de kant van de riem van één plaats (boordroeien); de uitkomst wordt bij het heropenen uit de ruwe gegevens opnieuw berekend. */
    suspend fun setSeatOar(id: Long, seat: Int, side: nl.roeicoach.core.OarSide) = dao.setSeatOar(id, seat, side.id)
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
        fun side(b: nl.roeicoach.core.ByPosition) = JSONObject().put("handle", curve(b.handle)).put("legs", curve(b.legs)).put("trunk", curve(b.trunk)).put("arms", curve(b.arms)).also { if (b.rest.isNotEmpty()) it.put("rest", curve(b.rest)) }
        return JSONObject().put("drive", side(o.drive)).put("recovery", side(o.recovery)).toString()
    }

    fun odiagramFrom(s: String?): nl.roeicoach.core.ODiagram? {
        if (s == null) return null
        val o = JSONObject(s)
        fun side(j: JSONObject) = nl.roeicoach.core.ByPosition(curveFrom(j.getJSONArray("handle")), curveFrom(j.getJSONArray("legs")), curveFrom(j.getJSONArray("trunk")), curveFrom(j.getJSONArray("arms")), if (j.has("rest")) curveFrom(j.getJSONArray("rest")) else emptyList())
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
