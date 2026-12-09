package nl.roeicoach.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import nl.roeicoach.analysis.AnalysisResult
import nl.roeicoach.analysis.CrewRaw
import nl.roeicoach.analysis.CrewResult
import nl.roeicoach.core.AnalysisMode
import nl.roeicoach.core.DEFAULT_PARAMS
import nl.roeicoach.core.EventDefinition
import nl.roeicoach.core.KPI_IDS
import nl.roeicoach.core.Kpis
import nl.roeicoach.core.OarSide
import nl.roeicoach.core.SegmentName
import nl.roeicoach.core.StrokeMethod
import nl.roeicoach.core.erg.ErgDeviceKind
import nl.roeicoach.erg.ErgAnalysis
import nl.roeicoach.erg.ErgFindingsBuilder
import nl.roeicoach.erg.ErgJson
import nl.roeicoach.erg.ErgLog
import nl.roeicoach.erg.ErgSessionData
import nl.roeicoach.erg.ErgSessionFiles
import nl.roeicoach.json.JsonArr
import nl.roeicoach.json.JsonNull
import nl.roeicoach.json.JsonObj
import nl.roeicoach.json.roundTo
import nl.roeicoach.live.SidecarClock
import nl.roeicoach.storage.writeBytes
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath
import kotlin.time.Clock
import kotlin.uuid.Uuid

/** Een heropende sessie: de rij uit de database, het opnieuw opgebouwde analyseresultaat en de afgeleide kentallen. */
class OpenedSession(val entity: SessionEntity, val result: AnalysisResult, val derived: SessionDerived)

/** Een heropende ploegsessie: de sessie van de slag, de plaatsen en de ploeguitkomst. */
class OpenedCrew(val entity: SessionEntity, val seats: List<SeatEntity>, val crew: CrewResult)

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
    val events: EventDefinition = EventDefinition.HAND_EXTREMA,
) {
    fun toJson(): String = JsonObj().put("method", method.id).put("mode", mode.name.lowercase()).put("delegate", delegate).put("hullTracking", hullTracking).put("events", events.id).toString()

    companion object {
        fun fromJson(s: String): SessionSettings {
            val o = JsonObj(s)
            return SessionSettings(
                StrokeMethod.entries.firstOrNull { it.id == o.optString("method") } ?: DEFAULT_PARAMS.strokes.method,
                if (o.optString("mode") == "offline") AnalysisMode.Offline else AnalysisMode.Live,
                o.optString("delegate", "CPU"), o.optBoolean("hullTracking", true),
                EventDefinition.entries.firstOrNull { it.id == o.optString("events") } ?: EventDefinition.HAND_EXTREMA,
            )
        }
    }
}

/**
 * Bewaart en opent sessies: de database (Room) voor de samenvatting en de kerngegevens per haal, en per sessie een map met het ruwe per-frame-bestand
 * ([RawStore]) en een miniatuur. Een sessie verwijderen haalt de rij en de map weg; de video zelf blijft staan.
 *
 * Dit is de interface voor de gedeelde code (ViewModels in `:shared`); [FileSessionStore] is de implementatie op Room en Okio voor Android en iOS. Paden zijn Okio-[Path]s
 * relatief aan [root] (de sessiemap van de app, op Android `filesDir/sessions`); de bestandsnamen en mapindeling zijn dezelfde als vóór fase 9b-5.
 */
interface SessionStore {
    /** Het bestandssysteem waarop [root] staat (`FileSystem.SYSTEM`, of een nepsysteem in tests). */
    val fileSystem: FileSystem

    /** De sessiemap: per sessie een submap (`<uuid>/raw.json.gz`, `thumb.jpg`, `erg-raw.jsonl.gz`, `seat<k>.json.gz`, `drone.json.gz`). */
    val root: Path

    fun observe(): Flow<List<SessionEntity>>
    suspend fun list(): List<SessionEntity>

    fun fileOf(entity: SessionEntity): Path
    /** De miniatuur van de sessie, of null als er geen is (of het bestand ontbreekt). */
    fun thumbOf(entity: SessionEntity): Path?
    fun ergFileOf(entity: SessionEntity): Path?

    /** Een nieuwe, unieke submapnaam voor een sessie. */
    fun newFolderName(): String

    /** Voegt een sessierij met haar halen toe (voor opslag buiten [save]: de drone-sessie); geeft het id. */
    suspend fun insert(entity: SessionEntity, strokes: List<StrokeEntity> = emptyList()): Long

    /**
     * Bewaart de analyse als sessie en geeft het id. `startSec` is het tijdstip in de video waar de analyse begon, `thumbJpeg` een optioneel voorbeeldbeeld (JPEG-bytes; het
     * coderen van een beeld is platformwerk en gebeurt door de aanroeper).
     */
    suspend fun save(
        result: AnalysisResult, videoUri: String, source: String, settings: SessionSettings, thumbJpeg: ByteArray? = null, name: String? = null, riderHeightCm: Int? = null,
        /** Ploegsessie: de ruwe uitkomst van alle plaatsen (`result` is de slag) en de bootsoort. */
        crewRaw: CrewRaw? = null, boatType: String? = null, oar: List<OarSide> = emptyList(),
        /** [ANALYSIS_PENDING] voor een live-opname die nog met het zware model geanalyseerd moet worden. */
        analysisState: String = ANALYSIS_DONE,
    ): Long

    /**
     * Vervangt het resultaat van een bestaande sessie door een nieuwe analyse (de zware analyse achteraf van een live-opname): het ruwe bestand, de samenvatting en de halen worden
     * overschreven, de sessie wordt "geanalyseerd". Naam, lengte, miniatuur, bron en erg-gegevens blijven; bij een erg-sessie worden de erg-rijen en de synchronisatie opnieuw
     * berekend op de nieuwe video-inpikken. Geeft false als de sessie niet (meer) bestaat.
     */
    suspend fun replaceResult(id: Long, result: AnalysisResult, settings: SessionSettings): Boolean

    /** Heropent een sessie: leest het ruwe bestand en draait alleen de rekenkern (geen beeldverwerking). */
    suspend fun open(id: Long): OpenedSession?

    /** Heropent een ploegsessie: leest het ruwe bestand van elke plaats en draait alleen de rekenkern. Null als het geen ploegsessie is. */
    suspend fun openCrew(id: Long): OpenedCrew?

    /** De erg-gegevens van een sessie uit de database (rijen en berekende synchronisatie); null zonder erg-opname of zonder leesbare gegevens. */
    suspend fun loadErg(e: SessionEntity): ErgSessionData?

    /**
     * Koppelt een erg-log aan een sessie: het log wordt naar de sessiemap gekopieerd (`<map>/erg-raw.jsonl.gz`) en het origineel verwijderd, de klokgegevens van het zijspoor gaan in de
     * synchronisatie-JSON (zodat herberekenen zonder zijspoor kan) en de analyse draait (halen, synchronisatie met de video-inpikken van de sessie).
     */
    suspend fun attachErg(id: Long, log: Path, clock: SidecarClock?, kind: ErgDeviceKind, deviceName: String, firmware: String?)

    /** Rekent de erg-analyse van een sessie opnieuw uit het ruwe log (en de video-inpikken uit de bewaarde halen); de handmatige schuif blijft. Geeft false zonder log. */
    suspend fun recomputeErg(id: Long): Boolean

    /** Bewaart de handmatige synchronisatieschuif (ms) van een sessie; de speler leest hem bij het openen. */
    suspend fun setErgManual(id: Long, ms: Double)

    suspend fun seats(id: Long): List<SeatEntity>
    suspend fun strokes(id: Long): List<StrokeEntity>
    suspend fun session(id: Long): SessionEntity?
    suspend fun rename(id: Long, name: String?)

    /** Bewaart de keuze van de coach voor het gemiddelde (null = automatisch) en werkt de samenvatting voor het vergelijken van sessies bij. */
    suspend fun setSelection(id: Long, manual: List<Int>?, d: SessionDerived)
    suspend fun setRiderHeight(id: Long, cm: Int?)

    /** Verwijdert de sessie uit de app (rij, ruwe bestand, miniatuur). De video zelf blijft staan. */
    suspend fun delete(id: Long)
    suspend fun count(): Int

    /** Verwijdert alle sessies uit de app (rijen, ruwe bestanden, miniaturen). De video's zelf blijven staan. */
    suspend fun deleteAll()

    /** Bewaart de kant van de riem van één plaats (boordroeien); de uitkomst wordt bij het heropenen uit de ruwe gegevens opnieuw berekend. */
    suspend fun setSeatOar(id: Long, seat: Int, side: OarSide)
}

/**
 * De standaardimplementatie van [SessionStore]: Room voor de rijen, Okio voor de bestanden.
 *
 * `sidecarDir`: map met de zijsporen en erg-logs van de live-opnames (`<naam>.roei.json`, `<naam>.erg-raw.jsonl.gz`); die gaan bij het verwijderen van een live-sessie mee.
 * `appVersion` komt in de rij (`appVersion`); `onWarning` krijgt meldingen die de app mag loggen (een mislukte erg-bevinding blokkeert het openen niet).
 */
class FileSessionStore(
    private val db: AppDatabase,
    override val root: Path,
    private val sidecarDir: Path? = null,
    override val fileSystem: FileSystem = FileSystem.SYSTEM,
    private val appVersion: String = "",
    private val onWarning: (String, Throwable) -> Unit = { _, _ -> },
    private val nowMillis: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) : SessionStore {
    private val fs get() = fileSystem
    private val dao get() = db.sessions()

    init { fs.createDirectories(root) }

    override fun observe(): Flow<List<SessionEntity>> = dao.observeSessions()
    override suspend fun list(): List<SessionEntity> = dao.sessions()

    override fun fileOf(entity: SessionEntity): Path = root / entity.rawFile
    override fun thumbOf(entity: SessionEntity): Path? = entity.thumbFile?.let { root / it }?.takeIf { fs.exists(it) }
    override fun ergFileOf(entity: SessionEntity): Path? = entity.ergFile?.let { root / it }
    override fun newFolderName(): String = Uuid.random().toString()

    override suspend fun insert(entity: SessionEntity, strokes: List<StrokeEntity>): Long = dao.saveSession(entity, strokes)

    override suspend fun save(
        result: AnalysisResult, videoUri: String, source: String, settings: SessionSettings, thumbJpeg: ByteArray?, name: String?, riderHeightCm: Int?,
        crewRaw: CrewRaw?, boatType: String?, oar: List<OarSide>, analysisState: String,
    ): Long = withContext(Dispatchers.IO) {
        val sub = newFolderName()
        val rawRel = "$sub/raw.json.gz"
        RawStore.write(fs, root / rawRel, RawBundle(result.raw, result.gps))
        var thumbRel: String? = null
        if (thumbJpeg != null) {
            thumbRel = "$sub/thumb.jpg"
            fs.writeBytes(root / thumbRel, thumbJpeg)
        }
        val d = SessionAnalytics.derive(result, riderHeightCm, null)
        val raw = result.raw
        val roi = raw.initialRoi
        val foot = raw.footTapPx
        val footMode = if (foot == null) "none" else if (raw.footAuto) "auto" else "tap"
        val s = SessionEntity(
            createdAt = nowMillis(), source = source, videoUri = videoUri, videoName = result.fileName, name = name, riderHeightCm = riderHeightCm,
            videoWidth = result.video.width, videoHeight = result.video.height, videoRotation = result.video.rotation, durationSec = result.video.durationSec, fps = result.fps,
            roiX = roi.x, roiY = roi.y, roiW = roi.w, roiH = roi.h, startSec = raw.startSec, footMode = footMode, footTapX = foot?.x, footTapY = foot?.y,
            settingsJson = settings.toJson(), appVersion = appVersion, analysisVersion = SessionAnalytics.VERSION, rawFile = rawRel, thumbFile = thumbRel,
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
            if (k > 0) { rel = "$sub/seat$k.json.gz"; RawStore.write(fs, root / rel, RawBundle(r, emptyList())) }
            SeatEntity(
                sessionId = 0, seat = k, label = seatLabel(k, n), rawFile = rel, direction = crewRaw.direction, vetoed = crewRaw.vetoed[k], missing = crewRaw.missing[k],
                detectedFraction = r.detectedFrames.toDouble() / maxOf(1, r.frames.size), oarSide = (oar.getOrNull(k) ?: OarSide.None).id,
            )
        }
        dao.saveCrewSession(s, d.strokes.map { strokeEntity(it) }, seats)
    }

    override suspend fun replaceResult(id: Long, result: AnalysisResult, settings: SessionSettings): Boolean = withContext(Dispatchers.IO) {
        val old = dao.session(id) ?: return@withContext false
        RawStore.write(fs, root / old.rawFile, RawBundle(result.raw, result.gps))
        val d = SessionAnalytics.derive(result, old.riderHeightCm, null)
        val raw = result.raw
        val roi = raw.initialRoi
        val foot = raw.footTapPx
        val updated = old.copy(
            videoWidth = result.video.width, videoHeight = result.video.height, videoRotation = result.video.rotation, durationSec = result.video.durationSec, fps = result.fps,
            roiX = roi.x, roiY = roi.y, roiW = roi.w, roiH = roi.h, startSec = raw.startSec, footMode = if (foot == null) "none" else if (raw.footAuto) "auto" else "tap", footTapX = foot?.x, footTapY = foot?.y,
            settingsJson = settings.toJson(), appVersion = appVersion, analysisVersion = SessionAnalytics.VERSION,
            strokeCount = d.strokes.size, reliableCount = d.reliableCount, meanSpm = d.meanSpm, spmStd = d.spmStd, hasGps = result.gps.isNotEmpty(), torsoPx = d.quality?.torsoPx,
            kpiMeanJson = d.kpiMean?.let { SessionJson.kpis(it) }, kpiSpreadJson = d.kpiSpread?.let { SessionJson.kpis(it) }, odiagramJson = d.odiagram?.let { SessionJson.odiagram(it) },
            selectionJson = null, analysisState = ANALYSIS_DONE,
        )
        dao.replaceAnalysis(updated, d.strokes.map { strokeEntity(it) })
        if (updated.ergFile != null) recomputeErg(id)
        true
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

    override suspend fun open(id: Long): OpenedSession? = withContext(Dispatchers.Default) {
        val e = dao.session(id) ?: return@withContext null
        val bundle = RawStore.read(fs, fileOf(e))
        val st = SessionSettings.fromJson(e.settingsJson)
        val params = DEFAULT_PARAMS.copy(strokes = DEFAULT_PARAMS.strokes.copy(method = st.method, eventDefinition = st.events))
        var r = AnalysisResult.compute(e.videoName, bundle.raw, params, st.mode)
        if (bundle.gps.isNotEmpty()) r = r.withGps(bundle.gps)
        // ergometer: bij een oudere versie van de erg-analyse eerst opnieuw berekenen uit het ruwe log
        var ent = e
        if (e.ergFile != null && e.ergAnalysisVersion < ErgAnalysis.VERSION) { recomputeErg(id); ent = dao.session(id) ?: e }
        val derived = SessionAnalytics.derive(r, ent.riderHeightCm, SessionJson.selectionFrom(ent.selectionJson))
        // gecombineerde analyse (stap E): bevindingen uit de erg-rijen en de videoanalyse; niet bewaard, altijd actueel
        loadErg(ent)?.let { erg -> r = r.withErg(erg.withCombined(runCatching { ErgFindingsBuilder.build(erg, derived) }.onFailure { onWarning("erg-bevindingen mislukt", it) }.getOrNull())) }
        OpenedSession(ent, r, derived)
    }

    override suspend fun openCrew(id: Long): OpenedCrew? = withContext(Dispatchers.Default) {
        val e = dao.session(id) ?: return@withContext null
        val seats = dao.seats(id)
        if (e.boatType == null || seats.isEmpty()) return@withContext null
        val raws = seats.map { se -> RawStore.read(fs, root / (if (se.seat == 0 || se.rawFile.isEmpty()) e.rawFile else se.rawFile)).raw }
        val st = SessionSettings.fromJson(e.settingsJson)
        val params = DEFAULT_PARAMS.copy(strokes = DEFAULT_PARAMS.strokes.copy(method = st.method, eventDefinition = st.events))
        val craw = CrewRaw(raws, IntArray(seats.size) { seats[it].vetoed }, IntArray(seats.size) { seats[it].missing }, seats[0].direction)
        OpenedCrew(e, seats, CrewResult.compute(e.videoName, craw, params, st.mode, seats.map { OarSide.of(it.oarSide) }, e.riderHeightCm))
    }

    // ---- ergometer (schema 6) ----

    override suspend fun loadErg(e: SessionEntity): ErgSessionData? = withContext(Dispatchers.IO) {
        if (e.ergFile == null || e.ergKind == null || e.ergSyncJson == null) return@withContext null
        val kind = runCatching { ErgDeviceKind.valueOf(e.ergKind) }.getOrNull() ?: return@withContext null
        val rows = dao.ergStrokes(e.id).map { ErgJson.fromEntity(it) }
        ErgSessionData(e.id, kind, e.ergName ?: kind.name, e.ergFirmware, ErgJson.syncFromJson(e.ergSyncJson), rows, e.ergManualMs)
    }

    override suspend fun attachErg(id: Long, log: Path, clock: SidecarClock?, kind: ErgDeviceKind, deviceName: String, firmware: String?) = withContext(Dispatchers.IO) {
        val e = dao.session(id) ?: return@withContext
        val rel = (e.rawFile.toPath().parent?.resolve(ErgSessionFiles.RAW_NAME) ?: ErgSessionFiles.RAW_NAME.toPath()).toString()
        val target = root / rel
        target.parent?.let { fs.createDirectories(it) }
        val same = log.normalized() == target.normalized()
        if (!same) fs.copy(log, target)
        // eerst de sync-JSON met alleen de klok (de analyse vult hem aan); daarna rekenen
        dao.setErg(id, kind.name, deviceName, firmware, ErgAnalysis.modeOf(kind).name, JsonObj().put("clock", clockJson(clock)).toString(), rel, 0)
        recomputeErg(id)
        if (!same) fs.delete(log)
    }

    private fun clockJson(c: SidecarClock?): Any = c?.let {
        JsonObj().put("frame0CameraNs", it.frame0CameraNs).put("timestampSource", it.timestampSource).put("refElapsedRealtimeNs", it.refElapsedRealtimeNs).put("refNanoTimeNs", it.refNanoTimeNs)
    } ?: JsonNull

    override suspend fun recomputeErg(id: Long): Boolean = withContext(Dispatchers.IO) {
        val e = dao.session(id) ?: return@withContext false
        val file = ergFileOf(e)?.takeIf { fs.exists(it) } ?: return@withContext false
        val kind = runCatching { ErgDeviceKind.valueOf(e.ergKind ?: "") }.getOrNull() ?: return@withContext false
        val log = ErgLog.read(fs, file)
        val clock = ErgJson.clockFromJson(e.ergSyncJson)
        val catches = dao.strokes(id).map { it.catchSec }
        val c = ErgAnalysis.compute(log, kind, clock, catches)
        dao.replaceErg(id, c.rows.mapIndexed { i, r -> ErgJson.toEntity(i, r) }, c.sync.mode.name, ErgJson.syncToJson(c.sync, clock), ErgAnalysis.VERSION, e.ergKind, e.ergName, e.ergFirmware, e.ergFile)
        true
    }

    override suspend fun setErgManual(id: Long, ms: Double) = dao.setErgManual(id, ms)

    override suspend fun seats(id: Long): List<SeatEntity> = dao.seats(id)
    override suspend fun strokes(id: Long): List<StrokeEntity> = dao.strokes(id)
    override suspend fun session(id: Long): SessionEntity? = dao.session(id)
    override suspend fun rename(id: Long, name: String?) = dao.rename(id, name?.trim()?.ifEmpty { null })

    override suspend fun setSelection(id: Long, manual: List<Int>?, d: SessionDerived) = dao.setSelection(
        id, manual?.let { SessionJson.selection(it) }, d.kpiMean?.let { SessionJson.kpis(it) }, d.kpiSpread?.let { SessionJson.kpis(it) }, d.odiagram?.let { SessionJson.odiagram(it) },
    )
    override suspend fun setRiderHeight(id: Long, cm: Int?) = dao.setRiderHeight(id, cm)

    override suspend fun delete(id: Long) = withContext(Dispatchers.IO) {
        val e = dao.session(id)
        dao.delete(id)
        if (e != null) {
            // de sessiemap (ruw bestand, miniatuur, erg-log): alleen een submap rechtstreeks onder de sessiemap
            (root / e.rawFile).parent?.takeIf { it.parent == root }?.let { fs.deleteRecursively(it) }
            // het zijspoor en de erg-log van een live-opname in de app-map; de kopieën in gedeelde opslag (Documents/Roei-coach, Movies/Roei-coach) blijven staan
            if (e.source == SOURCE_LIVE) sidecarDir?.let { sd ->
                val base = e.videoName.removeSuffix(".mp4")
                for (name in listOf("$base.roei.json", "$base.erg-raw.jsonl.gz")) fs.delete(sd / name)
            }
        }
    }

    override suspend fun count(): Int = dao.count()

    override suspend fun deleteAll() { for (id in dao.allIds()) delete(id) }

    override suspend fun setSeatOar(id: Long, seat: Int, side: OarSide) = dao.setSeatOar(id, seat, side.id)
}

/** JSON-codering van de kentallen, het O-diagram, het segmentprofiel en de volgorde-timing in de database. */
object SessionJson {
    private fun num(x: Double?): Any = if (x == null || x.isNaN() || x.isInfinite()) JsonNull else roundTo(x, 6)

    fun kpis(k: Kpis): String = JsonObj().also { o -> for (id in KPI_IDS) k[id]?.let { o.put(id, num(it)) } }.toString()

    fun selection(l: List<Int>): String = JsonArr().also { a -> l.forEach { a.put(it) } }.toString()
    fun selectionFrom(s: String?): List<Int>? = s?.let { runCatching { JsonArr(it).let { a -> List(a.length()) { i -> a.getInt(i) } } }.getOrNull() }

    fun kpisFrom(s: String?): Kpis? {
        if (s == null) return null
        val o = JsonObj(s)
        return KPI_IDS.associateWith { if (o.has(it) && !o.isNull(it)) o.getDouble(it) else null }
    }

    private fun curve(c: List<Double?>) = JsonArr().also { a -> c.forEach { a.put(num(it)) } }
    private fun curveFrom(a: JsonArr): List<Double?> = List(a.length()) { if (a.isNull(it)) null else a.getDouble(it) }

    fun odiagram(o: nl.roeicoach.core.ODiagram): String {
        fun side(b: nl.roeicoach.core.ByPosition) = JsonObj().put("handle", curve(b.handle)).put("legs", curve(b.legs)).put("trunk", curve(b.trunk)).put("arms", curve(b.arms)).also { if (b.rest.isNotEmpty()) it.put("rest", curve(b.rest)) }
        return JsonObj().put("drive", side(o.drive)).put("recovery", side(o.recovery)).toString()
    }

    fun odiagramFrom(s: String?): nl.roeicoach.core.ODiagram? {
        if (s == null) return null
        val o = JsonObj(s)
        fun side(j: JsonObj) = nl.roeicoach.core.ByPosition(curveFrom(j.getJSONArray("handle")), curveFrom(j.getJSONArray("legs")), curveFrom(j.getJSONArray("trunk")), curveFrom(j.getJSONArray("arms")), if (j.has("rest")) curveFrom(j.getJSONArray("rest")) else emptyList())
        return nl.roeicoach.core.ODiagram(side(o.getJSONObject("drive")), side(o.getJSONObject("recovery")))
    }

    fun profile(p: List<List<Double?>>): String = JsonObj().put("legs", curve(p[0])).put("trunk", curve(p[1])).put("arms", curve(p[2])).toString()

    fun sequence(t: nl.roeicoach.core.SequenceTiming): String {
        fun seg(m: nl.roeicoach.core.SegmentMs) = JsonObj().also { o -> for (s in SegmentName.entries) o.put(s.id, num(m[s])) }
        fun findings(l: List<nl.roeicoach.core.SequenceFinding>) = JsonArr().also { a -> l.forEach { a.put(JsonObj().put("kind", it.kind.id).put("leadMs", num(it.leadMs))) } }
        return JsonObj().put("driveMs", num(t.driveMs)).put("recoveryMs", num(t.recoveryMs))
            .put("drivePeakMs", seg(t.drivePeakMs)).put("recoveryPeakMs", seg(t.recoveryPeakMs)).put("driveOnsetMs", seg(t.driveOnsetMs)).put("recoveryOnsetMs", seg(t.recoveryOnsetMs))
            .put("driveFindings", findings(t.driveFindings)).put("recoveryFindings", findings(t.recoveryFindings)).toString()
    }
}
