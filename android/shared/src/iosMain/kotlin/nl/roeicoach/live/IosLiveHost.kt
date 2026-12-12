package nl.roeicoach.live

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import kotlinx.coroutines.runBlocking
import nl.roeicoach.analysis.PoseDetectorFactory
import nl.roeicoach.data.LiveSessions
import nl.roeicoach.data.SOURCE_LIVE
import nl.roeicoach.data.ANALYSIS_PENDING
import nl.roeicoach.data.SessionStore
import nl.roeicoach.data.appSupportDir
import nl.roeicoach.gallery.iosThumbnailJpeg
import nl.roeicoach.shared.pose.IosPoseDetectorFactory
import nl.roeicoach.ui.AppSettings
import nl.roeicoach.ui.KeyValueStore
import nl.roeicoach.ui.UserDefaultsStore
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath
import platform.AVFoundation.AVAuthorizationStatusAuthorized
import platform.AVFoundation.AVCaptureDevice
import platform.AVFoundation.AVMediaTypeAudio
import platform.AVFoundation.authorizationStatusForMediaType
import nl.roeicoach.gallery.iosVideoUrl
import nl.roeicoach.gallery.resolveIosVideoPath
import nl.roeicoach.ui.logInfo
import platform.Foundation.NSBundle
import platform.Photos.PHAccessLevelAddOnly
import platform.Photos.PHAssetCreationRequest
import platform.Photos.PHAssetResourceCreationOptions
import platform.Photos.PHAssetResourceTypeVideo
import platform.Photos.PHAuthorizationStatusAuthorized
import platform.Photos.PHAuthorizationStatusLimited
import platform.Photos.PHAuthorizationStatusNotDetermined
import platform.Photos.PHPhotoLibrary
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSLocale
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSNumber
import platform.Foundation.valueForKey
import platform.Foundation.NSUserDefaults
import platform.UIKit.UIDevice
import platform.posix.uname
import platform.posix.utsname
import kotlin.math.roundToInt

/** The same keys as Android's "live" preferences, in NSUserDefaults under the prefix `live.`. */
private class PrefixedStore(private val prefix: String, private val inner: KeyValueStore) : KeyValueStore {
    override fun getBoolean(key: String, default: Boolean) = inner.getBoolean(prefix + key, default)
    override fun getInt(key: String, default: Int) = inner.getInt(prefix + key, default)
    override fun getString(key: String) = inner.getString(prefix + key)
    override fun putBoolean(key: String, value: Boolean) = inner.putBoolean(prefix + key, value)
    override fun putInt(key: String, value: Int) = inner.putInt(prefix + key, value)
    override fun putString(key: String, value: String) = inner.putString(prefix + key, value)
}

@OptIn(ExperimentalForeignApi::class)
private fun machineId(): String = memScoped {
    val u = alloc<utsname>()
    if (uname(u.ptr) == 0) u.machine.toKString() else UIDevice.currentDevice.model
}

/** The iOS implementation of [LiveHost] (phase 9c-4). GPS comes from CoreLocation ([IosGps]); `-livegps debug` (CI) replaces it by a simulated boat ([SimulatedGps]). */
class IosLiveHost(private val settings: AppSettings, private val store: SessionStore, private val version: String) : LiveHost {
    private val defaults = NSUserDefaults.standardUserDefaults
    override val runtime: LiveRuntime = IosLiveRuntime
    override val detectors: PoseDetectorFactory = IosPoseDetectorFactory
    override val prefs: KeyValueStore = PrefixedStore("live.", UserDefaultsStore())
    /** CI only (`-livedebug YES`): shows the debug line of the HUD, as the Android debug build does. */
    override val isDebuggable: Boolean = defaults.boolForKey("livedebug")
    override val recorderHost: LiveRecorderHost = IosRecorderHost(settings, store, version)
    override val deviceProbe: DeviceProbe = IosDeviceProbe()
    override val deviceInfo = LiveDeviceInfo(version, (NSBundle.mainBundle.objectForInfoDictionaryKey("CFBundleVersion") as? String) ?: "-", "Apple", machineId(), UIDevice.currentDevice.systemVersion, null)
    override fun livePreferGpu(): Boolean = settings.useGpu
    override fun newGps(onFix: (GpsFix) -> Unit): LiveGps = if (defaults.stringForKey("livegps") == "debug") SimulatedGps(onFix) else IosGps(onFix)
}

class IosRecorderHost(private val settings: AppSettings, private val store: SessionStore, private val version: String) : LiveRecorderHost {
    override val fileSystem: FileSystem = FileSystem.SYSTEM
    override val sidecarDir: Path get() = (appSupportDir().toString() + "/sidecars").toPath()

    override fun newName(): String {
        val f = NSDateFormatter()
        f.locale = NSLocale("en_US_POSIX")
        f.dateFormat = "yyyyMMdd-HHmmss"
        return "Roei-coach-" + f.stringFromDate(NSDate())
    }

    override fun hasAudioPermission(): Boolean = AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeAudio) == AVAuthorizationStatusAuthorized
    override val appVersion: String get() = version
    override val appBuild: String get() = (NSBundle.mainBundle.objectForInfoDictionaryKey("CFBundleVersion") as? String) ?: "-"
    @OptIn(ExperimentalForeignApi::class)
    override val deviceName: String get() = "Apple ${machineId()}"
    override val osVersion: String get() = "iOS ${UIDevice.currentDevice.systemVersion}"

    /**
     * A copy of the video in the Photos library, so the recording shows up in the phone's gallery like on Android (MediaStore). Add-only access: the app can add, but not read or change the library,
     * so no "Roei-coach" album (Android's `Movies/Roei-coach` folder) can be made; the original file name is kept. The app's own file stays the source of the session. Asks for the permission at
     * the first save. The CI demo logs the outcome as `PHOTOS_SAVE`.
     */
    override fun addToLibrary(videoUri: String, onResult: (LibraryResult) -> Unit) {
        val url = iosVideoUrl(videoUri)
        val name = resolveIosVideoPath(videoUri).substringAfterLast('/')
        fun finish(r: LibraryResult, detail: String) { logInfo("RoeiCoach", "PHOTOS_SAVE result=$r $detail name=$name"); onResult(r) }
        fun save() {
            PHPhotoLibrary.sharedPhotoLibrary().performChanges({
                val request = PHAssetCreationRequest.creationRequestForAsset()
                val options = PHAssetResourceCreationOptions()
                options.originalFilename = name
                options.shouldMoveFile = false // a copy: the session keeps its own file
                request.addResourceWithType(PHAssetResourceTypeVideo, fileURL = url, options = options)
            }) { ok, error -> if (ok) finish(LibraryResult.Saved, "") else finish(LibraryResult.Failed, "error=${error?.localizedDescription}") }
        }
        fun allowed(s: Long) = s == PHAuthorizationStatusAuthorized || s == PHAuthorizationStatusLimited
        val status = PHPhotoLibrary.authorizationStatusForAccessLevel(PHAccessLevelAddOnly)
        when {
            allowed(status) -> save()
            status == PHAuthorizationStatusNotDetermined -> PHPhotoLibrary.requestAuthorizationForAccessLevel(PHAccessLevelAddOnly) { s ->
                if (allowed(s)) save() else finish(LibraryResult.Denied, "status=$s")
            }
            else -> finish(LibraryResult.Denied, "status=$status")
        }
    }

    /** iOS has no Documents copy: the sidecar stays with the app (the video is in the app's own folder too). */
    override fun copySidecarToDocuments(file: Path, name: String) {}

    /**
     * The same as `SessionRecorder.saveLive` on Android: the raw frames of the sidecar through the calculation core ([LiveSessions.liveResult]), the session marked "not yet analysed"
     * until the heavy analysis has run on the video, with a thumbnail of the video.
     */
    override fun saveSession(data: SidecarData, videoName: String, videoUri: String, fps: Double): Long? = runBlocking {
        val (result, sessionSettings) = LiveSessions.liveResult(data, videoName, fps, settings.eventDefinition)
        store.save(result, videoUri, SOURCE_LIVE, sessionSettings, iosThumbnailJpeg(videoUri, 1.0), analysisState = ANALYSIS_PENDING)
    }
}

/**
 * Battery level and thermal state of the phone. iOS has no charge counter or current, so those stay unknown; the thermal state (nominal, fair, serious, critical) is mapped onto the Android scale
 * (0 none, 1 light, 3 severe, 4 critical) so that the sidecar and the info line read the same on both platforms.
 */
class IosDeviceProbe : DeviceProbe {
    init { UIDevice.currentDevice.batteryMonitoringEnabled = true }

    override fun read(tSec: Double): DeviceSample {
        val level = UIDevice.currentDevice.batteryLevel // -1 if unknown (the simulator)
        val pct = if (level < 0f) 0 else (level * 100f).roundToInt()
        // ProcessInfo.ThermalState: nominal 0, fair 1, serious 2, critical 3 (read through key-value coding)
        val thermal = when ((NSProcessInfo.processInfo.valueForKey("thermalState") as? NSNumber)?.intValue ?: 0) {
            1 -> 1
            2 -> 3
            3 -> 4
            else -> 0
        }
        return DeviceSample(tSec, pct, 0L, null, thermal, null)
    }
}
