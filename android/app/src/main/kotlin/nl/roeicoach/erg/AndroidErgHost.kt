package nl.roeicoach.erg

import android.app.Application
import android.os.SystemClock
import nl.roeicoach.data.SessionStore
import nl.roeicoach.data.attachErg
import nl.roeicoach.data.ergFileOfAsFile
import nl.roeicoach.core.erg.ErgDeviceKind
import nl.roeicoach.live.RecordHooks
import nl.roeicoach.live.SidecarReader
import nl.roeicoach.live.readGpsOnly
import nl.roeicoach.ui.appVersion
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** De Android-invulling van [ErgHost]: BLE (`Pm5Source`, `FtmsRowerSource`, `BleScanner`), logbestanden (`ErgRecorder`) en delen (`ErgShare`). Gedrag gelijk aan vóór fase 9b-6. */
class AndroidErgHost(private val app: Application) : ErgHost {
    private val store by lazy { SessionStore(app) }
    override val scanner: ErgScanner = BleScanner(app)
    override val appVersion: String = appVersion(app)

    override fun bleSource(choice: ErgChoice, device: ErgDeviceInfo): ErgometerSource? = when (choice) {
        ErgChoice.PM5 -> Pm5Source(app, device.address, device.name)
        ErgChoice.FTMS -> FtmsRowerSource(app, device.address, device.name)
        else -> null
    }

    private fun logDir(sessionMode: Boolean) = if (sessionMode) File(app.getExternalFilesDir(null), "sidecars") else ErgShare.logDir(app)

    override fun newLog(sessionMode: Boolean, choice: ErgChoice, name: String, src: ErgometerSource): ErgLogSink {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val file = if (sessionMode) File(logDir(true), "pending-erg-$stamp.erg-raw.jsonl.gz") else ErgShare.newLogFile(app, choice.name.lowercase(), stamp)
        return ErgRecorder(file, ErgLogHeader(name, src.kind.name, (src.state.value as? ErgConnState.Connected)?.firmware, src.capabilities.value, SystemClock.elapsedRealtimeNanos(), System.currentTimeMillis(), appVersion))
    }

    override fun deleteFile(path: String) { File(path).delete() }

    override suspend fun finishRecording(name: String, sessionId: Long, rowerName: String, finishedLog: String, kind: ErgDeviceKind, deviceName: String, firmware: String?): String? {
        // sessienaam = naam van de roeier (zelfde veld als elders)
        if (rowerName.isNotBlank()) runCatching { store.rename(sessionId, rowerName) }
        val finished = File(finishedLog)
        val clock = runCatching { SidecarReader.readGpsOnly(File(finished.parentFile, "$name.roei.json")).clock }.getOrNull()
        store.attachErg(sessionId, finished, clock, kind, deviceName, firmware)
        return store.session(sessionId)?.let { e -> store.ergFileOfAsFile(e)?.path }
    }

    override fun shareableLog(current: ErgLogSink?, lastRecordingLog: String?): String? {
        if (current != null && current.packetCount > 0) {
            val name = File(current.path).name
            val target = File(File(ErgShare.logDir(app), "share"), name.removePrefix("pending-erg-").let { "ruwe-data-$it" })
            if (current.snapshotTo(target.path)) return target.path
        }
        return lastRecordingLog ?: ErgShare.latestLog(app)?.path
    }

    override fun shareLog(path: String) = ErgShare.share(app, File(path))
}

/** De ergometer-ViewModel voor Android, zoals voorheen met alleen de `Application` (de invulling zit in [AndroidErgHost]). */
fun ErgViewModel(app: Application): ErgViewModel = ErgViewModel(AndroidErgHost(app))

/** Haken voor de opname van de Live-camera (de erg-log krijgt de naam van de opname en wordt bij het stoppen afgesloten). */
val ErgViewModel.recordHooks: RecordHooks
    get() = object : RecordHooks {
        override fun onStarted(name: String, sidecarDir: File) = onRecordingStarted(name, sidecarDir.path)
        override fun onFinished(name: String, ok: Boolean, sessionId: Long?) = onRecordingFinished(name, ok, sessionId)
    }
