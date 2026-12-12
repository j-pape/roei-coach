package nl.roeicoach.live

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.provider.MediaStore
import kotlinx.coroutines.runBlocking
import nl.roeicoach.BuildConfig
import nl.roeicoach.analysis.AndroidPoseDetectorFactory
import nl.roeicoach.analysis.AnalysisInfo
import nl.roeicoach.analysis.PoseDetectorFactory
import nl.roeicoach.data.SessionRecorder
import nl.roeicoach.ui.KeyValueStore
import nl.roeicoach.ui.SharedPreferencesStore
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toOkioPath
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The Android implementation of [LiveHost] (phase 9c-4): the code that used to be spread over `LiveViewModel`, `LiveRecorder` and `DeviceMonitor`, unchanged. */
class AndroidLiveHost(private val app: Application) : LiveHost {
    override val runtime: LiveRuntime = AndroidLiveRuntime
    override val detectors: PoseDetectorFactory = AndroidPoseDetectorFactory(app)
    override val prefs: KeyValueStore = SharedPreferencesStore(app.getSharedPreferences("live", Context.MODE_PRIVATE))
    override val isDebuggable: Boolean = AnalysisInfo.isDebuggable(app)
    override val recorderHost: LiveRecorderHost = AndroidRecorderHost(app)
    override val deviceProbe: DeviceProbe = AndroidDeviceProbe(app)
    override val deviceInfo = LiveDeviceInfo(BuildConfig.VERSION_NAME, BuildConfig.BUILD_TIME, Build.MANUFACTURER, Build.MODEL, Build.VERSION.RELEASE, Build.VERSION.SDK_INT)
    override fun newGps(onFix: (GpsFix) -> Unit): LiveGps = GpsTracker(app, onFix)
}

class AndroidRecorderHost(private val app: Application) : LiveRecorderHost {
    override val fileSystem: FileSystem = FileSystem.SYSTEM
    override val sidecarDir: Path get() = File(app.getExternalFilesDir(null), "sidecars").toOkioPath()
    override fun newName(): String = "Roei-coach-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
    override fun hasAudioPermission(): Boolean = app.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    override val appVersion: String get() = BuildConfig.VERSION_NAME
    override val appBuild: String get() = BuildConfig.BUILD_TIME
    override val deviceName: String get() = "${Build.MANUFACTURER} ${Build.MODEL}"
    override val osVersion: String get() = "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"

    /** Copy of the sidecar in Documents/Roei-coach (visible to the coach), next to the MP4 in Movies/Roei-coach. */
    override fun copySidecarToDocuments(file: Path, name: String) {
        try {
            val cv = ContentValues().apply {
                put(MediaStore.Files.FileColumns.DISPLAY_NAME, "$name.roei.json")
                put(MediaStore.Files.FileColumns.MIME_TYPE, "application/json")
                put(MediaStore.Files.FileColumns.RELATIVE_PATH, "Documents/Roei-coach")
            }
            val uri = app.contentResolver.insert(MediaStore.Files.getContentUri("external"), cv) ?: return
            app.contentResolver.openOutputStream(uri)?.use { o -> file.toFile().inputStream().use { it.copyTo(o) } }
        } catch (e: Exception) {
            android.util.Log.w("RoeiCoach", "copying sidecar to Documents failed", e)
        }
    }

    override fun saveSession(data: SidecarData, videoName: String, videoUri: String, fps: Double): Long? =
        runBlocking { SessionRecorder.saveLive(app, data, videoName, videoUri, fps) }
}

/**
 * Battery (%, charge in µAh, current) and thermal status (PowerManager), as `DeviceMonitor` always read them. On the emulator the battery gives no reliable values.
 */
class AndroidDeviceProbe(context: Context) : DeviceProbe {
    private val bm = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
    private val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager

    override fun read(tSec: Double): DeviceSample {
        val cc = bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
        val cur = bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        val headroom = if (Build.VERSION.SDK_INT >= 30) pm.getThermalHeadroom(10).takeIf { !it.isNaN() } else null
        return DeviceSample(
            tSec, bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY),
            if (cc == Long.MIN_VALUE) 0 else cc, if (cur == Long.MIN_VALUE || cur == 0L) null else cur / 1000.0, pm.currentThermalStatus, headroom,
        )
    }
}
