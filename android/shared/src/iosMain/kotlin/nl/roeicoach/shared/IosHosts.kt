package nl.roeicoach.shared

import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import nl.roeicoach.analysis.AnalysisResult
import nl.roeicoach.analysis.CrewExtractor
import nl.roeicoach.analysis.DetectMode
import nl.roeicoach.analysis.PoseModel
import nl.roeicoach.analysis.PoseUse
import nl.roeicoach.analysis.RiderExtractor
import kotlinx.cinterop.alloc
import kotlinx.cinterop.ptr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import nl.roeicoach.core.torsoMeasure
import nl.roeicoach.gallery.IosFrameSource
import nl.roeicoach.gallery.IosVideoStore
import nl.roeicoach.gallery.iosPreviewFrame
import nl.roeicoach.gallery.iosThumbnailJpeg
import nl.roeicoach.gallery.toArgbImage
import nl.roeicoach.shared.pose.IosPoseDetectorFactory
import nl.roeicoach.ui.logInfo
import nl.roeicoach.ui.logWarn
import nl.roeicoach.analysis.CrewRaw
import nl.roeicoach.analysis.CrewReference
import nl.roeicoach.analysis.CrewResult
import nl.roeicoach.core.AnalysisMode
import nl.roeicoach.core.AnalysisParams
import nl.roeicoach.core.DEFAULT_PARAMS
import nl.roeicoach.core.withEventDefinition
import nl.roeicoach.ui.AppSettings
import nl.roeicoach.core.OarSide
import nl.roeicoach.core.Pose
import nl.roeicoach.core.Pt
import nl.roeicoach.core.Roi
import nl.roeicoach.core.erg.ErgDeviceKind
import nl.roeicoach.data.LiveSessions
import nl.roeicoach.data.OpenedSession
import nl.roeicoach.data.RawStore
import nl.roeicoach.data.SessionEntity
import nl.roeicoach.data.SessionSettings
import nl.roeicoach.data.SessionStore
import nl.roeicoach.erg.BluetoothAccess
import nl.roeicoach.erg.ErgBlock
import nl.roeicoach.erg.ErgConnState
import nl.roeicoach.erg.ErgChoice
import nl.roeicoach.erg.ErgDeviceInfo
import nl.roeicoach.erg.ErgHost
import nl.roeicoach.erg.ErgLogSink
import nl.roeicoach.erg.ErgScanTarget
import nl.roeicoach.erg.ErgScanner
import nl.roeicoach.erg.ErgometerSource
import nl.roeicoach.export.ExportOptions
import nl.roeicoach.gallery.ClockVideoPlayer
import nl.roeicoach.gallery.DroneHandle
import nl.roeicoach.gallery.ExportedVideo
import nl.roeicoach.gallery.GalleryHost
import nl.roeicoach.gallery.IosVideoPlayer
import nl.roeicoach.gallery.RiderRequest
import nl.roeicoach.gallery.VideoPlayer
import nl.roeicoach.gallery.iosVideoExists
import nl.roeicoach.gallery.iosVideoUrl
import nl.roeicoach.gallery.resolveIosVideoPath
import nl.roeicoach.gallery.probeIosVideo
import nl.roeicoach.sessions.IosFrameProvider
import nl.roeicoach.sessions.IosReportPdf
import nl.roeicoach.sessions.Reference
import nl.roeicoach.sessions.SessionsHost
import nl.roeicoach.sessions.Texts
import nl.roeicoach.shared.resources.Res
import nl.roeicoach.shared.resources.erg_err_no_ble
import nl.roeicoach.sessions.displayName
import nl.roeicoach.ui.fmt
import nl.roeicoach.ui.shareIosFile
import nl.roeicoach.ui.str
import nl.roeicoach.video.AutoPick
import nl.roeicoach.video.VideoInfo

// The iOS implementation of the platform interfaces of phase 9b-6 (analysing since 9c-2, the PDF report and sharing since 9c-3). What has no iOS code yet (the drone mode and video export never, camera 9c-4,
// Bluetooth 9c-5) reports "niet beschikbaar"; the screens then leave those buttons disabled. Storage, ViewModels, screens and computation are shared and do work with the fake data.

/** The app version from the Info.plist (the same value the Swift host passes to `MainViewController`). */
fun iosAppVersion(): String = platform.Foundation.NSBundle.mainBundle.objectForInfoDictionaryKey("CFBundleShortVersionString") as? String ?: ""

private fun notYet(what: String): Nothing = throw UnsupportedOperationException("$what is op iOS nog niet beschikbaar (volgt in 9c)")

class IosSessionsHost(private val settings: AppSettings) : SessionsHost {
    override fun videoAvailable(videoUri: String): Boolean = iosVideoExists(videoUri)
    override val canReanalyse: Boolean = true

    /**
     * The heavy after-the-fact analysis of a saved live recording (phase 9c-4), the same as `SessionReanalysis` on Android: the heavy model on the saved video, with the follow frame of the live
     * recording as the start frame; GPS comes from the session's raw file.
     */
    override suspend fun reanalyse(store: SessionStore, e: SessionEntity, onProgress: (done: Int, total: Int) -> Unit): Pair<AnalysisResult, SessionSettings> {
        val bundle = RawStore.read(store.fileSystem, store.fileOf(e))
        val (roi, startSec) = LiveSessions.startOf(bundle.raw)
        val useGpu = settings.useGpu
        val raw = RiderExtractor.extract(IosFrameSource(e.videoUri), IosPoseDetectorFactory, roi, startSec, preferGpu = useGpu, footTap = null, hullTracking = true, autoFoot = true, onProgress = onProgress)
        val params = DEFAULT_PARAMS.withEventDefinition(settings.eventDefinition)
        val mode = AnalysisMode.Live
        var r = AnalysisResult.compute(e.videoName, raw, params, mode)
        if (bundle.gps.isNotEmpty()) r = r.withGps(bundle.gps)
        return r to SessionSettings(params.strokes.method, mode, if (useGpu) "GPU" else "CPU", true, params.strokes.eventDefinition)
    }
    override val canShareReport: Boolean = true

    /** The PDF report (the common layout of `ReportPdf` on CoreGraphics) in the temporary folder, then the iOS share sheet. For a session with an ergometer the still frames come from the session video. */
    override suspend fun shareReport(o: OpenedSession, selected: Int?, ref: Reference?, extras: List<Reference>, texts: Texts) {
        val path = withContext(Dispatchers.Default) {
            val file = IosReportPdf.sharedDir() + "/" + IosReportPdf.safeName(o.entity.displayName()) + "-rapport.pdf"
            IosReportPdf.write(file, o, selected, ref, extras, texts, ergFrames = if (o.result.erg != null) IosFrameProvider(o.entity.videoUri) else null)
            file
        }
        shareIosFile(path)
    }

    override suspend fun openDrone(store: SessionStore, gallery: nl.roeicoach.gallery.GalleryViewModel, id: Long): Boolean = false

    /** A video copy stays as long as a session refers to it; after a session is deleted the copy that no longer belongs to anything is removed. */
    override suspend fun afterDelete(store: SessionStore) {
        val (removed, kept) = IosVideoStore.cleanup(store)
        logInfo("RoeiCoach", "VIDEO_CLEANUP removed=$removed kept=$kept")
    }
}

class IosGalleryHost : GalleryHost {
    override val isDebuggable: Boolean = false
    override fun analysisInfo(result: AnalysisResult): String =
        "file: ${result.fileName}\nframes: ${result.frames.size}\nstrokes: ${result.strokeList.size}\nduration: ${fmt(result.video.durationSec, 1)} s\ncore: ${result.coreMs} ms" +
            "\nimage processing: ${result.raw.elapsedMs} ms (${result.raw.timing.decoderName}, ${result.raw.timing.delegate})"

    // Analysing on iOS (phase 9c-2): the same orchestration as Android (`RiderExtractor`, `CrewExtractor` in :core), with AVAssetReader as FrameSource and MediaPipe via the Swift bridge.
    override val canAnalyse: Boolean = true
    override val supportsDrone: Boolean = false
    override val canExport: Boolean = false

    /** AVPlayer (9c-1). If the video file does not exist (the fake data of `-demo` has none), a player with its own clock runs, so the overlay runs on a plain background. */
    override fun createPlayer(uri: String, durationSec: Double, muted: Boolean): VideoPlayer =
        if (iosVideoExists(uri)) IosVideoPlayer(iosVideoUrl(uri), muted) else ClockVideoPlayer((durationSec * 1000).toLong())

    override suspend fun probe(uri: String): VideoInfo {
        IosVideoStore.active = uri
        return probeIosVideo(uri)
    }

    override suspend fun previewFrame(uri: String, timeSec: Double): ImageBitmap = iosPreviewFrame(uri, timeSec)

    /** Find persons on the full preview image (model full, IMAGE mode, up to 5 persons) and let [AutoPick] decide whether the app may choose itself; same steps as Android. */
    override suspend fun autoDecide(preview: ImageBitmap, info: VideoInfo): AutoPick.Decision = try {
        val persons = detectPersons(preview, 5)
        val cands = persons.mapNotNull { p ->
            val m = torsoMeasure(p, 0.4, info.width.toDouble(), info.height.toDouble()) ?: return@mapNotNull null
            AutoPick.Candidate(m.x, m.y, m.torsoPx / info.height)
        }
        AutoPick.decide(cands)
    } catch (e: Exception) {
        logWarn("RoeiCoach", "automatic rider choice failed", e)
        AutoPick.Decision.NeedsTap(AutoPick.NeedsTapReason.NoPerson)
    }

    override suspend fun findPoses(preview: ImageBitmap, max: Int): List<Pose> = detectPersons(preview, max)

    private suspend fun detectPersons(preview: ImageBitmap, max: Int): List<Pose> = withContext(Dispatchers.Default) {
        val image = preview.toArgbImage()
        IosPoseDetectorFactory.create(PoseModel.forUse(PoseUse.FindPersons), DetectMode.IMAGE, max, false).use { it.detect(image, 0) }
    }

    override suspend fun analyseRider(req: RiderRequest, onProgress: (done: Int, total: Int) -> Unit): AnalysisResult = withContext(Dispatchers.Default) {
        val source = IosFrameSource(req.uri)
        val raw = RiderExtractor.extract(source, IosPoseDetectorFactory, req.roi, req.startSec, preferGpu = req.preferGpu, footTap = req.footTap, hullTracking = req.hullTracking, autoFoot = req.autoFoot, hullStride = req.hullStride, onProgress = onProgress)
        logInfo("RoeiCoach", "ANALYSE_TIMING frames=${raw.frames.size} detected=${raw.detectedFrames} totalMs=${raw.elapsedMs} " +
            "perFrameMs=${if (raw.frames.isEmpty()) 0 else raw.elapsedMs / raw.frames.size} poseMs=${raw.timing.poseMs} cropMs=${raw.timing.cropMs} decodeMs=${raw.timing.decodeMs} " +
            "copyMs=${(source.copyMsTotal).toLong()} delegate=${raw.timing.delegate} peakMemMb=${peakMemoryMb()}")
        AnalysisResult.compute(displayName(req.uri), raw, req.params, req.mode)
    }

    override suspend fun analyseCrew(uri: String, seeds: List<Roi>, startSec: Double, preferGpu: Boolean, params: AnalysisParams, mode: AnalysisMode, oar: List<OarSide>, heightCm: Int?, onProgress: (done: Int, total: Int) -> Unit): Pair<CrewRaw, CrewResult> =
        withContext(Dispatchers.Default) {
            val raw = CrewExtractor.extract(IosFrameSource(uri), IosPoseDetectorFactory, seeds, startSec, preferGpu = preferGpu, onProgress = onProgress)
            raw to CrewResult.compute(displayName(uri), raw, params, mode, oar, heightCm)
        }

    override suspend fun analyseDrone(uri: String, info: VideoInfo, startSec: Double, tap: Pt, onProgress: (done: Int, total: Int) -> Unit): DroneHandle = notYet("De drone-modus")
    override suspend fun thumbnail(uri: String, startSec: Double): ByteArray? = withContext(Dispatchers.Default) { iosThumbnailJpeg(uri, startSec) }
    override suspend fun saveDrone(store: SessionStore, handle: DroneHandle, uri: String, startSec: Double): Long = notYet("De drone-modus")
    override suspend fun shareCrewReport(store: SessionStore, sessionId: Long, boatType: String, crew: CrewResult, highlight: Int?, references: List<CrewReference>) {
        val path = withContext(Dispatchers.Default) {
            val o = store.open(sessionId) ?: error("session not found")
            val d = o.derived
            val file = IosReportPdf.sharedDir() + "/ploeg-" + IosReportPdf.safeName(boatType) + "-rapport.pdf"
            IosReportPdf.write(file, o, null, null, emptyList(), Texts(d.torsoMeters, d.torsoFromHeight, iosAppVersion()), crew, highlight, references)
            file
        }
        shareIosFile(path)
    }
    override suspend fun shareDroneReport(handle: DroneHandle) = notYet("De drone-modus")
    override suspend fun exportVideo(uri: String, result: AnalysisResult, opts: ExportOptions, onProgress: (done: Int, total: Int) -> Unit): ExportedVideo = notYet("Video exporteren")

    private fun displayName(uri: String): String = IosVideoStore.nameFor(uri) ?: resolveIosVideoPath(uri).substringAfterLast('/')

    override fun videoName(uri: String): String? = IosVideoStore.nameFor(uri)
}

/** Peak resident memory of the process in MB (for the timing indication in the log); -1 if it cannot be read. */
@OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
fun peakMemoryMb(): Long = kotlinx.cinterop.memScoped {
    val ru = alloc<platform.posix.rusage>()
    if (platform.posix.getrusage(platform.posix.RUSAGE_SELF, ru.ptr) == 0) ru.ru_maxrss / (1024 * 1024) else -1L // in bytes on Darwin
}

/** Finds nothing: Bluetooth on the iPhone comes in 9c-5. */
object NoErgScanner : ErgScanner {
    override val devices: StateFlow<List<ErgDeviceInfo>> = MutableStateFlow(emptyList())
    override val state: StateFlow<ErgConnState> = MutableStateFlow(ErgConnState.Idle)
    override fun start(target: ErgScanTarget, timeoutMs: Long) {}
    override fun stop() {}
}

class IosErgHost(override val appVersion: String) : ErgHost {
    override val scanner: ErgScanner = NoErgScanner
    override fun bleSource(choice: ErgChoice, device: ErgDeviceInfo): ErgometerSource? = null
    override fun newLog(sessionMode: Boolean, choice: ErgChoice, name: String, src: ErgometerSource): ErgLogSink? = null
    override fun deleteFile(path: String) {}
    override suspend fun finishRecording(name: String, sessionId: Long, rowerName: String, finishedLog: String, kind: ErgDeviceKind, deviceName: String, firmware: String?): String? = null
    override fun shareableLog(current: ErgLogSink?, lastRecordingLog: String?): String? = null
    override fun shareLog(path: String) {}
}

/** Bluetooth is not on the iPhone yet: the notice says so. */
object IosBluetoothAccess : BluetoothAccess {
    override fun check(): ErgBlock? = ErgBlock.NO_BLE
    override fun message(b: ErgBlock): String = str(Res.string.erg_err_no_ble)
    override fun request(b: ErgBlock) {}
}
