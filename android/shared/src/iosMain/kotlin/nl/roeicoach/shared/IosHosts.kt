package nl.roeicoach.shared

import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import nl.roeicoach.analysis.AnalysisResult
import nl.roeicoach.analysis.CrewRaw
import nl.roeicoach.analysis.CrewReference
import nl.roeicoach.analysis.CrewResult
import nl.roeicoach.core.AnalysisMode
import nl.roeicoach.core.AnalysisParams
import nl.roeicoach.core.OarSide
import nl.roeicoach.core.Pose
import nl.roeicoach.core.Pt
import nl.roeicoach.core.Roi
import nl.roeicoach.core.erg.ErgDeviceKind
import nl.roeicoach.data.OpenedSession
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
import nl.roeicoach.gallery.probeIosVideo
import nl.roeicoach.sessions.Reference
import nl.roeicoach.sessions.SessionsHost
import nl.roeicoach.sessions.Texts
import nl.roeicoach.shared.resources.Res
import nl.roeicoach.shared.resources.erg_err_no_ble
import nl.roeicoach.ui.fmt
import nl.roeicoach.ui.str
import nl.roeicoach.video.AutoPick
import nl.roeicoach.video.VideoInfo

// De iOS-invulling van de platforminterfaces van fase 9b-6. Wat nog geen iOS-code heeft (analyseren 9c-2, pdf en delen 9c-3, camera 9c-4,
// Bluetooth 9c-5) meldt "niet beschikbaar"; de schermen laten die knoppen dan uit. Opslag, ViewModels, schermen en rekenwerk zijn wel gedeeld en werken met de nepdata.

private fun notYet(what: String): Nothing = throw UnsupportedOperationException("$what is op iOS nog niet beschikbaar (volgt in 9c)")

class IosSessionsHost : SessionsHost {
    override fun videoAvailable(videoUri: String): Boolean = iosVideoExists(videoUri)
    override val canReanalyse: Boolean = false
    override suspend fun reanalyse(store: SessionStore, e: SessionEntity, onProgress: (done: Int, total: Int) -> Unit): Pair<AnalysisResult, SessionSettings> = notYet("Opnieuw analyseren")
    override val canShareReport: Boolean = false
    override suspend fun shareReport(o: OpenedSession, selected: Int?, ref: Reference?, extras: List<Reference>, texts: Texts) = notYet("Het pdf-rapport")
    override suspend fun openDrone(store: SessionStore, gallery: nl.roeicoach.gallery.GalleryViewModel, id: Long): Boolean = false
}

class IosGalleryHost : GalleryHost {
    override val isDebuggable: Boolean = false
    override fun analysisInfo(result: AnalysisResult): String =
        "bestand: ${result.fileName}\nbeelden: ${result.frames.size}\nhalen: ${result.strokeList.size}\nduur: ${fmt(result.video.durationSec, 1)} s\nrekenkern: ${result.coreMs} ms"
    override val canAnalyse: Boolean = false
    override val supportsDrone: Boolean = false
    override val canExport: Boolean = false

    /** AVPlayer (9c-1). Bestaat het videobestand niet (de nepdata van `-demo` heeft er geen), dan loopt een speler met een eigen klok, zodat de overlay loopt op een egale achtergrond. */
    override fun createPlayer(uri: String, durationSec: Double, muted: Boolean): VideoPlayer =
        if (iosVideoExists(uri)) IosVideoPlayer(iosVideoUrl(uri), muted) else ClockVideoPlayer((durationSec * 1000).toLong())

    override suspend fun probe(uri: String): VideoInfo = probeIosVideo(uri)
    override suspend fun previewFrame(uri: String, timeSec: Double): ImageBitmap = notYet("Een beeld uit de video")
    override suspend fun autoDecide(preview: ImageBitmap, info: VideoInfo): AutoPick.Decision = notYet("Automatisch een roeier kiezen")
    override suspend fun findPoses(preview: ImageBitmap, max: Int): List<Pose> = notYet("Personen zoeken")
    override suspend fun analyseRider(req: RiderRequest, onProgress: (done: Int, total: Int) -> Unit): AnalysisResult = notYet("Analyseren")
    override suspend fun analyseCrew(uri: String, seeds: List<Roi>, startSec: Double, preferGpu: Boolean, params: AnalysisParams, mode: AnalysisMode, oar: List<OarSide>, heightCm: Int?, onProgress: (done: Int, total: Int) -> Unit): Pair<CrewRaw, CrewResult> = notYet("Een ploeg analyseren")
    override suspend fun analyseDrone(uri: String, info: VideoInfo, startSec: Double, tap: Pt, onProgress: (done: Int, total: Int) -> Unit): DroneHandle = notYet("De drone-modus")
    override suspend fun thumbnail(uri: String, startSec: Double): ByteArray? = null
    override suspend fun saveDrone(store: SessionStore, handle: DroneHandle, uri: String, startSec: Double): Long = notYet("De drone-modus")
    override suspend fun shareCrewReport(store: SessionStore, sessionId: Long, boatType: String, crew: CrewResult, highlight: Int?, references: List<CrewReference>) = notYet("Het ploegrapport")
    override suspend fun shareDroneReport(handle: DroneHandle) = notYet("De drone-modus")
    override suspend fun exportVideo(uri: String, result: AnalysisResult, opts: ExportOptions, onProgress: (done: Int, total: Int) -> Unit): ExportedVideo = notYet("Video exporteren")
}

/** Zoekt niets: Bluetooth op de iPhone komt in 9c-5. */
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

/** Bluetooth op de iPhone is er nog niet: de melding zegt dat. */
object IosBluetoothAccess : BluetoothAccess {
    override fun check(): ErgBlock? = ErgBlock.NO_BLE
    override fun message(b: ErgBlock): String = str(Res.string.erg_err_no_ble)
    override fun request(b: ErgBlock) {}
}
