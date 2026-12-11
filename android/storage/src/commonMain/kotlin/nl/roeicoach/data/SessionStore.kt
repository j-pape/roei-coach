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

/** A reopened session: the row from the database, the rebuilt analysis result and the derived metrics. */
class OpenedSession(val entity: SessionEntity, val result: AnalysisResult, val derived: SessionDerived)

/** A reopened crew session: the stroke seat's session, the seats and the crew outcome. */
class OpenedCrew(val entity: SessionEntity, val seats: List<SeatEntity>, val crew: CrewResult)

/** Name of a seat: stroke, bow (last) and the ones in between by number. */
fun seatLabel(k: Int, n: Int): String = when {
    k == 0 -> "slag"
    k == n - 1 -> "boeg"
    else -> "${n - k}"
}

/** Analysis settings needed to run the compute core the same way when reopening. */
class SessionSettings(
    val method: StrokeMethod, val mode: AnalysisMode, val delegate: String, val hullTracking: Boolean,
    /** What catch and finish are placed on; stored per session so reopening never silently changes definition. Sessions from before 0.8.0 lack the field: hand extrema. */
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
 * Stores and opens sessions: the database (Room) for the summary and the core data per stroke, and per session a folder with the raw per-frame file
 * ([RawStore]) and a thumbnail. Deleting a session removes the row and the folder; the video itself stays.
 *
 * This is the interface for the shared code (ViewModels in `:shared`); [FileSessionStore] is the implementation on Room and Okio for Android and iOS. Paths are Okio [Path]s
 * relative to [root] (the app's session folder, on Android `filesDir/sessions`); the file names and folder layout are the same as before phase 9b-5.
 */
interface SessionStore {
    /** The file system [root] lives on (`FileSystem.SYSTEM`, or a fake system in tests). */
    val fileSystem: FileSystem

    /** The session folder: one subfolder per session (`<uuid>/raw.json.gz`, `thumb.jpg`, `erg-raw.jsonl.gz`, `seat<k>.json.gz`, `drone.json.gz`). */
    val root: Path

    fun observe(): Flow<List<SessionEntity>>
    suspend fun list(): List<SessionEntity>

    fun fileOf(entity: SessionEntity): Path
    /** The session's thumbnail, or null if there is none (or the file is missing). */
    fun thumbOf(entity: SessionEntity): Path?
    fun ergFileOf(entity: SessionEntity): Path?

    /** A new, unique subfolder name for a session. */
    fun newFolderName(): String

    /** Adds a session row with its strokes (for storage outside [save]: the drone session); returns the id. */
    suspend fun insert(entity: SessionEntity, strokes: List<StrokeEntity> = emptyList()): Long

    /**
     * Stores the analysis as a session and returns the id. `startSec` is the time in the video where the analysis began, `thumbJpeg` an optional preview image (JPEG bytes; encoding
     * an image is platform work and is done by the caller).
     */
    suspend fun save(
        result: AnalysisResult, videoUri: String, source: String, settings: SessionSettings, thumbJpeg: ByteArray? = null, name: String? = null, riderHeightCm: Int? = null,
        /** Crew session: the raw outcome of all seats (`result` is the stroke seat) and the boat type. */
        crewRaw: CrewRaw? = null, boatType: String? = null, oar: List<OarSide> = emptyList(),
        /** [ANALYSIS_PENDING] for a live recording that still has to be analysed with the heavy model. */
        analysisState: String = ANALYSIS_DONE,
    ): Long

    /**
     * Replaces the result of an existing session with a new analysis (the heavy after-the-fact analysis of a live recording): the raw file, the summary and the strokes are
     * overwritten, the session becomes "analysed". Name, length, thumbnail, source and erg data remain; for an erg session the erg rows and the synchronisation are recomputed
     * on the new video catches. Returns false if the session no longer exists.
     */
    suspend fun replaceResult(id: Long, result: AnalysisResult, settings: SessionSettings): Boolean

    /** Reopens a session: reads the raw file and runs only the compute core (no image processing). */
    suspend fun open(id: Long): OpenedSession?

    /** Reopens a crew session: reads the raw file of each seat and runs only the compute core. Null if it is not a crew session. */
    suspend fun openCrew(id: Long): OpenedCrew?

    /** The erg data of a session from the database (rows and computed synchronisation); null without an erg recording or without readable data. */
    suspend fun loadErg(e: SessionEntity): ErgSessionData?

    /**
     * Links an erg log to a session: the log is copied to the session folder (`<folder>/erg-raw.jsonl.gz`) and the original deleted, the clock data of the sidecar goes into the
     * synchronisation JSON (so recomputing works without a sidecar) and the analysis runs (strokes, synchronisation with the session's video catches).
     */
    suspend fun attachErg(id: Long, log: Path, clock: SidecarClock?, kind: ErgDeviceKind, deviceName: String, firmware: String?)

    /** Recomputes the erg analysis of a session from the raw log (and the video catches from the stored strokes); the manual slider remains. Returns false without a log. */
    suspend fun recomputeErg(id: Long): Boolean

    /** Stores the manual synchronisation offset (ms) of a session; the player reads it when opening. */
    suspend fun setErgManual(id: Long, ms: Double)

    suspend fun seats(id: Long): List<SeatEntity>
    suspend fun strokes(id: Long): List<StrokeEntity>
    suspend fun session(id: Long): SessionEntity?
    suspend fun rename(id: Long, name: String?)

    /** Stores the coach's choice for the mean (null = automatic) and updates the summary used for comparing sessions. */
    suspend fun setSelection(id: Long, manual: List<Int>?, d: SessionDerived)
    suspend fun setRiderHeight(id: Long, cm: Int?)

    /** Removes the session from the app (row, raw file, thumbnail). The video itself stays. */
    suspend fun delete(id: Long)
    suspend fun count(): Int

    /** Removes all sessions from the app (rows, raw files, thumbnails). The videos themselves stay. */
    suspend fun deleteAll()

    /** Stores the oar side of one seat (sweep rowing); the outcome is recomputed from the raw data when reopening. */
    suspend fun setSeatOar(id: Long, seat: Int, side: OarSide)
}

/**
 * The default implementation of [SessionStore]: Room for the rows, Okio for the files.
 *
 * `sidecarDir`: folder with the sidecars and erg logs of the live recordings (`<name>.roei.json`, `<name>.erg-raw.jsonl.gz`); these go along when a live session is deleted.
 * `appVersion` goes into the row (`appVersion`); `onWarning` receives messages the app may log (a failed erg finding does not block opening).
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
        // crew: one raw file per seat (the stroke seat shares the session's)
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
        // ergometer: for an older version of the erg analysis, first recompute from the raw log
        var ent = e
        if (e.ergFile != null && e.ergAnalysisVersion < ErgAnalysis.VERSION) { recomputeErg(id); ent = dao.session(id) ?: e }
        val derived = SessionAnalytics.derive(r, ent.riderHeightCm, SessionJson.selectionFrom(ent.selectionJson))
        // combined analysis (step E): findings from the erg rows and the video analysis; not stored, always current
        loadErg(ent)?.let { erg -> r = r.withErg(erg.withCombined(runCatching { ErgFindingsBuilder.build(erg, derived) }.onFailure { onWarning("erg findings failed", it) }.getOrNull())) }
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
        // first the sync JSON with only the clock (the analysis fills it in); then compute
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
            // the session folder (raw file, thumbnail, erg log): only a subfolder directly under the session folder
            (root / e.rawFile).parent?.takeIf { it.parent == root }?.let { fs.deleteRecursively(it) }
            // the sidecar and erg log of a live recording in the app folder; the copies in shared storage (Documents/Roei-coach, Movies/Roei-coach) remain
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

/** JSON encoding of the metrics, the O-diagram, the segment profile and the sequence timing in the database. */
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
