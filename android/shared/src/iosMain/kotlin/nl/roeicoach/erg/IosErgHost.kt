package nl.roeicoach.erg

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import nl.roeicoach.core.erg.ErgDeviceKind
import nl.roeicoach.data.SessionStore
import nl.roeicoach.data.appSupportDir
import nl.roeicoach.live.SidecarReader
import nl.roeicoach.shared.resources.Res
import nl.roeicoach.shared.resources.erg_err_bt_off
import nl.roeicoach.shared.resources.erg_err_no_ble
import nl.roeicoach.shared.resources.erg_err_perm_ios
import nl.roeicoach.ui.elapsedMs
import nl.roeicoach.ui.epochMs
import nl.roeicoach.ui.logWarn
import nl.roeicoach.ui.phoneNanos
import nl.roeicoach.ui.shareIosFile
import nl.roeicoach.ui.str
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath
import platform.AVFoundation.AVAudioPlayer
import platform.Foundation.NSData
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSLocale
import platform.Foundation.NSURL
import platform.Foundation.create
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationOpenSettingsURLString

/** Notice for a block, in plain Dutch: the iPhone always has Bluetooth Low Energy, so `NO_BLE` also means "not available here" (the simulator). */
internal fun iosBlockMessage(b: ErgBlock): String = str(
    when (b) {
        ErgBlock.NO_BLE, ErgBlock.LOCATION_OFF -> Res.string.erg_err_no_ble
        ErgBlock.BLUETOOTH_OFF -> Res.string.erg_err_bt_off
        ErgBlock.NO_PERMISSION -> Res.string.erg_err_perm_ios
    },
)

/** The state a source reports instead of connecting when Bluetooth is not possible (the same mapping as `ErgPermissions.toState` on Android). */
internal fun iosPrecheck(): ErgConnState? = when (val b = IosBle.block()) {
    null -> null
    ErgBlock.BLUETOOTH_OFF -> ErgConnState.BluetoothOff
    ErgBlock.NO_PERMISSION -> ErgConnState.NoPermission
    else -> ErgConnState.Failed(iosBlockMessage(b))
}

/**
 * The iOS implementation of [ErgHost] (phase 9c-5): Bluetooth through CoreBluetooth ([IosLinkPeripheral] and [LinkErgSource]), the raw data log ([OkioErgRecorder]) in Application Support and sharing
 * through the share sheet. The same steps as `AndroidErgHost`: in the Ergometer mode the log starts as `sidecars/pending-erg-<stamp>.erg-raw.jsonl.gz` and gets the name of the recording; outside it
 * (the debug screen) it lives in `erg/`.
 */
class IosErgHost(override val appVersion: String, private val store: SessionStore, private val fs: FileSystem = FileSystem.SYSTEM) : ErgHost {
    override val scanner: ErgScanner = LinkErgScanner(IosLinkCentral, IosLinkClock, ::iosBlockMessage)

    private val ergDir: Path get() = appSupportDir() / "erg"
    private val sidecarDir: Path get() = appSupportDir() / "sidecars"

    override fun bleSource(choice: ErgChoice, device: ErgDeviceInfo): ErgometerSource? = when (choice) {
        ErgChoice.PM5 -> Pm5LinkSource(IosLinkPeripheral(device.address), IosLinkClock, device.name, ::iosPrecheck)
        ErgChoice.FTMS -> FtmsLinkSource(IosLinkPeripheral(device.address), IosLinkClock, device.name, ::iosPrecheck)
        else -> null
    }

    override fun newLog(sessionMode: Boolean, choice: ErgChoice, name: String, src: ErgometerSource): ErgLogSink {
        val stamp = stamp()
        val file = if (sessionMode) sidecarDir / "pending-erg-$stamp.erg-raw.jsonl.gz" else ergDir / "${choice.name.lowercase()}-$stamp.erg-raw.jsonl.gz"
        val header = ErgLogHeader(name, src.kind.name, (src.state.value as? ErgConnState.Connected)?.firmware, src.capabilities.value, phoneNanos(), epochMs(), appVersion)
        return OkioErgRecorder(fs, file, header, ::elapsedMs)
    }

    override fun deleteFile(path: String) { try { fs.delete(path.toPath()) } catch (_: Exception) {} }

    override suspend fun finishRecording(name: String, sessionId: Long, rowerName: String, finishedLog: String, kind: ErgDeviceKind, deviceName: String, firmware: String?): String? {
        // session name = name of the rower (same field as elsewhere)
        if (rowerName.isNotBlank()) runCatching { store.rename(sessionId, rowerName) }
        val finished = finishedLog.toPath()
        val clock = runCatching { SidecarReader.readGpsOnly(fs, (finished.parent ?: sidecarDir) / "$name.roei.json").clock }.getOrNull()
        store.attachErg(sessionId, finished, clock, kind, deviceName, firmware)
        return store.session(sessionId)?.let { e -> store.ergFileOf(e)?.toString() }
    }

    override fun shareableLog(current: ErgLogSink?, lastRecordingLog: String?): String? {
        if (current != null && current.packetCount > 0) {
            val name = current.path.substringAfterLast('/')
            val target = ergDir / "share" / ("ruwe-data-" + name.removePrefix("pending-erg-"))
            if (current.snapshotTo(target.toString())) return target.toString()
        }
        return lastRecordingLog ?: latestLog()
    }

    /** The newest log in `erg/` (by modification time), or null. */
    private fun latestLog(): String? = try {
        if (!fs.exists(ergDir)) null
        else fs.list(ergDir).filter { it.name.endsWith(".jsonl.gz") }.maxByOrNull { fs.metadataOrNull(it)?.lastModifiedAtMillis ?: 0L }?.toString()
    } catch (_: Exception) { null }

    override fun shareLog(path: String) = shareIosFile(path)

    private fun stamp(): String {
        val f = NSDateFormatter()
        f.locale = NSLocale("en_US_POSIX")
        f.dateFormat = "yyyyMMdd-HHmmss"
        return f.stringFromDate(NSDate.dateWithTimeIntervalSince1970(epochMs() / 1000.0))
    }
}

/**
 * Bluetooth permission and state on the iPhone. The first scan asks for permission by itself (creating the central manager shows the system dialog), so `check` only reports what is known
 * to be wrong: refused or restricted (`NO_PERMISSION`, with a button to the iOS settings, see [openSettings]), Bluetooth off, or no Bluetooth (the simulator).
 */
class IosBluetoothAccess : BluetoothAccess {
    private var resultHandler: () -> Unit = {}

    fun onResult(f: () -> Unit): IosBluetoothAccess { resultHandler = f; return this }

    override fun check(): ErgBlock? = IosBle.block()
    override fun message(b: ErgBlock): String = iosBlockMessage(b)

    override fun request(b: ErgBlock) {
        // refused: the system does not ask a second time, the button to the settings is the way; Bluetooth off: scan again as soon as it is on
        if (b == ErgBlock.BLUETOOTH_OFF) { IosBle.ensureStarted(); IosBle.whenPoweredOn { resultHandler() } }
    }

    override val openSettings: () -> Unit = {
        NSURL.URLWithString(UIApplicationOpenSettingsURLString)?.let { UIApplication.sharedApplication.openURL(it, options = emptyMap<Any?, Any?>(), completionHandler = null) }
    }
}

/** The sound signals through `AVAudioPlayer`: the tones of [ToneSynth] as a small WAV file in memory. Failures are logged and otherwise ignored (a missing beep must never stop a recording). */
@OptIn(ExperimentalForeignApi::class)
class IosErgBeeper : ErgBeeperPlayer {
    private var player: AVAudioPlayer? = null
    private val sampleRate = 22050

    override fun play(s: ErgSignal) {
        try {
            release()
            val wav = wavOf(ToneSynth.render(ErgSignalPatterns.of(s), sampleRate), sampleRate)
            val data = wav.usePinned { NSData.create(bytes = it.addressOf(0), length = wav.size.toULong()) }
            val p = AVAudioPlayer(data = data, error = null)
            p.prepareToPlay()
            p.play()
            player = p
        } catch (t: Throwable) {
            logWarn("RoeiCoach", "beep failed", t)
        }
    }

    override fun release() { player?.stop(); player = null }

    /** Mono 16-bit PCM in a WAV container (44-byte header). */
    private fun wavOf(pcm: ShortArray, rate: Int): ByteArray {
        val dataLen = pcm.size * 2
        val out = ByteArray(44 + dataLen)
        fun put32(at: Int, v: Int) { for (i in 0 until 4) out[at + i] = ((v ushr (8 * i)) and 0xFF).toByte() }
        fun put16(at: Int, v: Int) { out[at] = (v and 0xFF).toByte(); out[at + 1] = ((v ushr 8) and 0xFF).toByte() }
        "RIFF".encodeToByteArray().copyInto(out, 0); put32(4, 36 + dataLen)
        "WAVEfmt ".encodeToByteArray().copyInto(out, 8); put32(16, 16); put16(20, 1); put16(22, 1); put32(24, rate); put32(28, rate * 2); put16(32, 2); put16(34, 16)
        "data".encodeToByteArray().copyInto(out, 36); put32(40, dataLen)
        for (i in pcm.indices) put16(44 + 2 * i, pcm[i].toInt())
        return out
    }
}

@Composable
actual fun rememberErgBeeper(): ErgBeeperPlayer = remember { IosErgBeeper() }
