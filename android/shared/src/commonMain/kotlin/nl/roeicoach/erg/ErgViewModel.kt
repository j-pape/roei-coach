package nl.roeicoach.erg

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import nl.roeicoach.core.erg.ErgCapabilities
import nl.roeicoach.core.erg.ErgDeviceKind
import nl.roeicoach.core.erg.ForceCurve
import nl.roeicoach.core.erg.RawErgPacket
import nl.roeicoach.storage.Lock
import nl.roeicoach.ui.elapsedMs
import nl.roeicoach.ui.phoneNanos
import nl.roeicoach.ui.runBlockingPlatform

enum class ErgChoice(val label: String, val demo: Boolean = false) {
    PM5("PM5"), FTMS("WaterRower / FTMS"), DEMO_PM5("Demo PM5", true), DEMO_WATERROWER("Demo WaterRower", true)
}

/** De laatste getallen, zoals de schermen ze tonen. Alles wat nog niet kwam is null. */
data class ErgLive(
    val paceSec500: Double? = null, val powerW: Int? = null, val spm: Double? = null, val heartRate: Int? = null, val dragFactor: Int? = null,
    val distanceM: Double? = null, val strokeCount: Int? = null, val curve: ForceCurve? = null, val strokes: Int = 0, val rawPackets: Int = 0,
    val curvesDropped: Int = 0, val gaps: Int = 0, val anomalies: Int = 0, val lastNote: String? = null,
    /** Drive- en recoverytijd (s) van de laatste halen, zoals het apparaat ze meldt (alleen de PM5; bij FTMS leeg): bron voor de getoonde verhouding. */
    val driveSec: List<Double> = emptyList(), val recoverySec: List<Double> = emptyList(),
) {
    /** Recover per haal over de laatste 4 halen van het apparaat ([nl.roeicoach.core.LiveRatio]); null zonder (genoeg) tijden van het apparaat. */
    val ratio: Double? get() = nl.roeicoach.core.LiveRatio.recoveryPerDrive(driveSec, recoverySec)
}

/** Een ruwe-datalog die geschreven wordt (op Android `ErgRecorder`, gz-JSONL met aaneengesloten leden). Paden zijn tekst, zodat common er geen `File` voor nodig heeft. */
interface ErgLogSink {
    /** Het huidige pad van het bestand (verandert na [renameTo]). */
    val path: String
    val packetCount: Int
    fun write(p: RawErgPacket)
    fun note(phoneNanos: Long, text: String)
    fun info(phoneNanos: Long, key: String, value: String)

    /** Hernoemt het bestand terwijl het open is; false als het niet lukte (het pad blijft dan het oude). */
    fun renameTo(target: String): Boolean

    /** Maakt een geldige gzip-kopie zoals het log nu is, voor het delen terwijl de opname loopt. */
    fun snapshotTo(target: String): Boolean
    fun close()
}

/**
 * Wat het platform voor de ergometer levert. Android: BLE (`Pm5Source`, `FtmsRowerSource`, `BleScanner`), bestanden en delen (`AndroidErgHost` in :app). iOS: alleen de
 * demo-bronnen; BLE, het logbestand en delen komen in 9c-5 (tot dan zoekt de scanner niets en schrijft de opname geen log).
 */
interface ErgHost {
    val scanner: ErgScanner
    val appVersion: String

    /** BLE-bron voor een gevonden apparaat (PM5 of FTMS); null als dit platform dat (nog) niet kan. */
    fun bleSource(choice: ErgChoice, device: ErgDeviceInfo): ErgometerSource?

    /** Opent een nieuwe ruwe-datalog (in de Ergometer-stand een tijdelijke naam in de map van de zijsporen); null als dit platform geen log schrijft. */
    fun newLog(sessionMode: Boolean, choice: ErgChoice, name: String, src: ErgometerSource): ErgLogSink?

    fun deleteFile(path: String)

    /** Zet de naam van de roeier op de bewaarde sessie en koppelt het log (analyse en synchronisatie met de video); geeft het pad van het bewaarde log. */
    suspend fun finishRecording(name: String, sessionId: Long, rowerName: String, finishedLog: String, kind: ErgDeviceKind, deviceName: String, firmware: String?): String?

    /** Het bestand dat "Ruwe data delen" moet delen: een geldige kopie van de lopende log of de laatste opnamelog; null als er niets is. */
    fun shareableLog(current: ErgLogSink?, lastRecordingLog: String?): String?
    fun shareLog(path: String)
}

/**
 * Logica rond de ergometer: kiest een bron, verbindt, schrijft de ruwe log en houdt de live getallen bij. Twee gebruiksvormen:
 * het debug-testscherm (`ErgDebugScreen` in :app, log in `files/erg/`) en de Ergometer-stand (`sessionMode = true`): dan loopt de log vanaf het verbinden in een tijdelijke
 * naam in de map van de zijsporen, krijgt hij bij het starten van de opname de naam van de opname (`<naam>.erg-raw.jsonl.gz` naast `<naam>.roei.json`, zodat stap D hem kan
 * oppakken), wordt hij bij het stoppen afgesloten en begint er een nieuwe tijdelijke log voor een volgende opname.
 */
class ErgViewModel(val host: ErgHost) : ViewModel() {
    var open by mutableStateOf(false)

    /** De Ergometer-stand (ErgScreen) is open. */
    var screenOpen by mutableStateOf(false)
    var choice by mutableStateOf(ErgChoice.DEMO_PM5)
    val scanner: ErgScanner = host.scanner
    val state = MutableStateFlow<ErgConnState>(ErgConnState.Idle)
    val capabilities = MutableStateFlow<ErgCapabilities?>(null)
    val live = MutableStateFlow(ErgLive())

    /** Pad van het logbestand dat nu geschreven wordt (of null). */
    val logFile = MutableStateFlow<String?>(null)

    /** Ergometer-stand (true) of debug-testscherm (false). */
    var sessionMode = false

    /** Naam van de roeier voor de volgende opname (de sessienaam). */
    var rowerName by mutableStateOf("")

    /** De laatst afgesloten log van een opname (voor "Ruwe data delen" na afloop). */
    val lastRecordingLog = MutableStateFlow<String?>(null)
    var source: ErgometerSource? = null
        private set

    // ---- hands-free opnemen (zie ErgRecordFlow) ----
    val flow = ErgRecordFlow()
    val phase = MutableStateFlow(ErgRecordFlow.Phase.IDLE)
    /** Acties voor de camera (start en stop van de video-opname); de Ergometer-HUD voert ze uit. */
    val actions = Channel<ErgRecordFlow.Action>(Channel.UNLIMITED)
    val summary = MutableStateFlow<ErgSummary?>(null)
    private val summaryAcc = ErgSummaryAcc()
    private val recentStrokeNanos = ArrayList<Long>()
    private val recentLock = Lock()

    private fun nowMs() = elapsedMs()
    private fun publish(a: ErgRecordFlow.Action?) {
        phase.value = flow.phase
        if (a != null) {
            if (a is ErgRecordFlow.Action.StopRecording) summaryAcc.stop(nowMs(), flow.firstStrokeMs, a.reason)
            actions.trySend(a)
        }
    }

    /** De opnameknop van de camera in de Ergometer-stand: start (hands-free) of stopt. */
    fun onRecordButton() { if (flow.phase == ErgRecordFlow.Phase.IDLE) startHandsFree() else stopManual() }

    /** "Start": de video begint nu, de opname wacht op de eerste haal van de ergometer. */
    fun startHandsFree() { summaryAcc.begin(); summary.value = null; publish(flow.startNow(nowMs())) }
    fun startCountdown() { summaryAcc.begin(); summary.value = null; flow.startCountdown(nowMs()); publish(null) }

    /** Handmatig stoppen (of het aftellen afbreken). */
    fun stopManual() = publish(flow.manualStop(nowMs()))

    /** Ca. 4x per seconde aanroepen: het aftellen en de time-outs (geen halen meer). */
    fun tickFlow() = publish(flow.tick(nowMs()))

    /** Tijden (telefoonklok) van de laatste halen, voor het kiezen tussen meerdere personen in beeld. */
    fun recentStrokes(): List<Long> = recentLock.withLock { recentStrokeNanos.toList() }

    /** De opname is bewaard of mislukt: klaar voor een volgende. */
    fun recordingEnded() { flow.reset(); phase.value = flow.phase; summary.value = summaryAcc.build(); }
    private var recorder: ErgLogSink? = null
    private val jobs = ArrayList<Job>()
    private var recording = false

    val isDemo: Boolean get() = choice.demo
    val scanState: StateFlow<ErgConnState> get() = scanner.state

    fun scan() { scanner.start(if (choice == ErgChoice.FTMS) ErgScanTarget.FTMS else ErgScanTarget.PM5) }

    fun connect(device: ErgDeviceInfo?) {
        disconnect()
        scanner.stop()
        val src: ErgometerSource = when (choice) {
            ErgChoice.PM5, ErgChoice.FTMS -> host.bleSource(choice, device ?: return) ?: return
            ErgChoice.DEMO_PM5 -> DemoPm5Source(viewModelScope)
            ErgChoice.DEMO_WATERROWER -> DemoWaterRowerSource(viewModelScope)
        }
        source = src
        live.value = ErgLive()
        val name = device?.name ?: choice.label
        deviceName = name
        val rec = host.newLog(sessionMode, choice, name, src)
        recorder = rec
        logFile.value = rec?.path
        // verzamelaars eerst (de stromen hebben geen replay), dan pas verbinden
        jobs += viewModelScope.launch(Dispatchers.Default, start = CoroutineStart.UNDISPATCHED) {
            src.rawPackets.collect { p -> val r = recorder; if (r != null) { r.write(p); live.update { l -> l.copy(rawPackets = r.packetCount) } } }
        }
        jobs += viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            src.state.collect { s ->
                state.value = s
                recorder?.note(phoneNanos(), "toestand: $s")
                if (s is ErgConnState.Connected && s.firmware != null) recorder?.info(phoneNanos(), "firmware", s.firmware)
            }
        }
        jobs += viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            src.capabilities.collect { c -> capabilities.value = c; recorder?.info(phoneNanos(), "capabilities", c.toString()) }
        }
        jobs += viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            src.events.collect { e -> onEvent(src, e) }
        }
        src.connect()
    }

    private var deviceName = ""

    private fun onEvent(src: ErgometerSource, e: ErgEvent) {
        val rec = recorder
        when (e) {
            is ErgEvent.Sample -> {
                val s = e.sample
                publish(flow.onWorkoutState(nowMs(), s.workoutState))
                flow.onStrokeCount(nowMs(), s.strokeCount)
                phase.value = flow.phase
                live.update { l ->
                    l.copy(
                        paceSec500 = s.paceSec500 ?: l.paceSec500, powerW = s.powerW ?: l.powerW, spm = s.strokeRateSpm ?: l.spm, heartRate = s.heartRate ?: l.heartRate,
                        dragFactor = s.dragFactor ?: l.dragFactor, distanceM = s.distanceM ?: l.distanceM, strokeCount = s.strokeCount ?: l.strokeCount,
                        curve = src.currentStroke()?.forceCurve ?: l.curve,
                    )
                }
            }
            is ErgEvent.Stroke -> {
                recentLock.withLock { recentStrokeNanos.add(e.stroke.phoneNanos); while (recentStrokeNanos.size > 30) recentStrokeNanos.removeAt(0) }
                if (flow.phase == ErgRecordFlow.Phase.ACTIVE) summaryAcc.stroke(e.stroke.powerW, e.stroke.splitSec500)
                live.update { l ->
                    val d = e.stroke.driveTimeSec; val r = e.stroke.recoveryTimeSec
                    val ok = d != null && r != null && d > 0.0 && r > 0.0
                    l.copy(
                        strokes = l.strokes + 1, curve = e.stroke.forceCurve ?: l.curve, powerW = e.stroke.powerW ?: l.powerW,
                        driveSec = if (ok) (l.driveSec + d!!).takeLast(8) else l.driveSec, recoverySec = if (ok) (l.recoverySec + r!!).takeLast(8) else l.recoverySec,
                    )
                }
            }
            is ErgEvent.CurveDropped -> { live.update { it.copy(curvesDropped = it.curvesDropped + 1) }; rec?.note(e.phoneNanos, "krachtcurve weggegooid: ${e.info.reason}") }
            is ErgEvent.Anomaly -> { live.update { it.copy(anomalies = it.anomalies + 1) }; rec?.note(e.phoneNanos, "afwijking ${e.kind}: ${e.detail}") }
            is ErgEvent.Gap -> { live.update { it.copy(gaps = it.gaps + 1) }; rec?.note(e.phoneNanos, "gat vanaf ${e.fromNanos}: ${e.reason}") }
            is ErgEvent.Note -> { live.update { it.copy(lastNote = e.text) }; rec?.note(e.phoneNanos, e.text) }
            is ErgEvent.Undecoded -> rec?.note(e.phoneNanos, "niet gedecodeerd 0x${e.characteristic.toString(16)}: ${e.reason}")
        }
    }

    /** De opname van de Live-camera is gestart: de erg-log krijgt de naam van de opname (naast het zijspoor in `sidecarDir`). */
    fun onRecordingStarted(name: String, sidecarDir: String) {
        val rec = recorder ?: return
        val target = sidecarDir.trimEnd('/') + "/" + name + ".erg-raw.jsonl.gz"
        val ok = rec.renameTo(target)
        val t = phoneNanos()
        rec.info(t, "recording", name)
        rec.note(t, "opname gestart: $name (rower: ${rowerName.ifBlank { "-" }})")
        if (ok) logFile.value = target
        recording = true
    }

    /** De opname is klaar (of mislukt: `ok` = false); `sessionId` is de bewaarde sessie, of null. Het log gaat naar de sessie, of wordt weggegooid bij een mislukking. */
    fun onRecordingFinished(name: String, ok: Boolean, sessionId: Long?) {
        val rec = recorder
        recording = false
        recordingEnded()
        if (rec != null) {
            val t = phoneNanos()
            rec.note(t, "opname gestopt: $name ok=$ok sessie=${sessionId ?: "-"}")
            val finished = rec.path
            rec.close()
            var keep: String? = finished
            if (ok && sessionId != null) {
                // het log naar de sessiemap, analyse en synchronisatie met de video-inpikken (stap D); het log blijft bij een mislukking staan naast het zijspoor
                runCatching {
                    runBlockingPlatform {
                        val kind = source?.kind ?: ErgDeviceKind.PM5
                        keep = host.finishRecording(name, sessionId, rowerName, finished, kind, deviceName, (source?.state?.value as? ErgConnState.Connected)?.firmware) ?: finished
                    }
                }.onFailure { nl.roeicoach.ui.logError("RoeiCoach", "erg-log aan sessie koppelen mislukt", it) }
            }
            if (ok) lastRecordingLog.value = keep else host.deleteFile(finished)
            // nieuwe tijdelijke log voor een volgende opname, zolang de verbinding er is
            val src = source
            recorder = if (src != null && src.state.value !is ErgConnState.Idle) host.newLog(sessionMode, choice, deviceName, src).also { logFile.value = it?.path } else null
        }
    }

    /**
     * Het bestand dat "Ruwe data delen" moet delen: een geldige gzip-kopie van de lopende log (het lopende lid wordt afgesloten, de opname schrijft door), of de laatst afgesloten
     * opnamelog. Null als er niets is.
     */
    fun shareableLog(): String? = host.shareableLog(recorder, lastRecordingLog.value)

    /** Alleen demo: laat de verbinding 4 s wegvallen om de weergave te testen. */
    fun simulateLoss() { (source as? DemoErgSource)?.simulateConnectionLoss(phoneNanos(), 4_000_000_000L) }

    fun disconnect() = stop(sync = false)

    private fun stop(sync: Boolean) {
        val s = source; val r = recorder; val j = ArrayList(jobs)
        source = null; recorder = null; jobs.clear()
        s?.disconnect()
        val finish = {
            j.forEach { it.cancel() }
            r?.let { rr ->
                val f = rr.path
                rr.close()
                // een tijdelijke log zonder opname eraan hoort nergens bij
                if (f.substringAfterLast('/').startsWith("pending-erg-")) host.deleteFile(f)
            }
        }
        if (sync || s == null) { finish(); return }
        // de laatste gebeurtenissen (haal afgeven, toestand) nog laten binnenkomen voordat de log dichtgaat
        viewModelScope.launch { kotlinx.coroutines.delay(300); finish() }
    }

    override fun onCleared() { stop(sync = true); scanner.stop() }
}

/** Korte samenvatting na het stoppen: halen, duur vanaf de eerste haal, gemiddeld vermogen en split, en waarom de opname stopte. */
data class ErgSummary(val strokes: Int, val durationSec: Double, val avgPowerW: Int?, val avgSplitSec: Double?, val reason: ErgRecordFlow.StopReason?)

class ErgSummaryAcc {
    private var strokes = 0
    private var powerSum = 0.0; private var powerN = 0
    private var splitSum = 0.0; private var splitN = 0
    private var durationSec = 0.0
    private var reason: ErgRecordFlow.StopReason? = null

    fun begin() { strokes = 0; powerSum = 0.0; powerN = 0; splitSum = 0.0; splitN = 0; durationSec = 0.0; reason = null }
    fun stroke(powerW: Int?, splitSec: Double?) {
        strokes++
        if (powerW != null) { powerSum += powerW; powerN++ }
        if (splitSec != null) { splitSum += splitSec; splitN++ }
    }
    fun stop(nowMs: Long, firstStrokeMs: Long?, r: ErgRecordFlow.StopReason) { durationSec = if (firstStrokeMs == null) 0.0 else (nowMs - firstStrokeMs).coerceAtLeast(0) / 1000.0; reason = r }
    fun build() = ErgSummary(strokes, durationSec, if (powerN > 0) (powerSum / powerN).toInt() else null, if (splitN > 0) splitSum / splitN else null, reason)
}
