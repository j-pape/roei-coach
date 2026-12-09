package nl.roeicoach.erg

import android.app.Application
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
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
import nl.roeicoach.live.RecordHooks
import nl.roeicoach.ui.appVersion
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import nl.roeicoach.live.SidecarReader
import nl.roeicoach.live.readGpsOnly
import nl.roeicoach.data.attachErg
import nl.roeicoach.data.ergFileOfAsFile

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

/**
 * Logica rond de ergometer: kiest een bron, verbindt, schrijft de ruwe log en houdt de live getallen bij. Twee gebruiksvormen:
 * het debug-testscherm ([ErgDebugScreen], log in `files/erg/`) en de Ergometer-stand (`sessionMode = true`): dan loopt de log vanaf het verbinden in een tijdelijke
 * naam in de map van de zijsporen, krijgt hij bij het starten van de opname de naam van de opname (`<naam>.erg-raw.jsonl.gz` naast `<naam>.roei.json`, zodat stap D hem kan
 * oppakken), wordt hij bij het stoppen afgesloten en begint er een nieuwe tijdelijke log voor een volgende opname.
 */
class ErgViewModel(app: Application) : AndroidViewModel(app) {
    var open by mutableStateOf(false)

    /** De Ergometer-stand (ErgScreen) is open. */
    var screenOpen by mutableStateOf(false)
    var choice by mutableStateOf(ErgChoice.DEMO_PM5)
    val scanner = BleScanner(app)
    val state = MutableStateFlow<ErgConnState>(ErgConnState.Idle)
    val capabilities = MutableStateFlow<ErgCapabilities?>(null)
    val live = MutableStateFlow(ErgLive())
    val logFile = MutableStateFlow<File?>(null)

    /** Ergometer-stand (true) of debug-testscherm (false). */
    var sessionMode = false

    /** Naam van de roeier voor de volgende opname (de sessienaam). */
    var rowerName by mutableStateOf("")

    /** De laatst afgesloten log van een opname (voor "Ruwe data delen" na afloop). */
    val lastRecordingLog = MutableStateFlow<File?>(null)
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

    private fun nowMs() = SystemClock.elapsedRealtime()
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
    fun recentStrokes(): List<Long> = synchronized(recentStrokeNanos) { recentStrokeNanos.toList() }

    /** De opname is bewaard of mislukt: klaar voor een volgende. */
    fun recordingEnded() { flow.reset(); phase.value = flow.phase; summary.value = summaryAcc.build(); }
    private var recorder: ErgRecorder? = null
    private val jobs = ArrayList<Job>()
    private var recording = false

    val isDemo: Boolean get() = choice.demo
    val scanState: StateFlow<ErgConnState> get() = scanner.state

    fun scan() { scanner.start(if (choice == ErgChoice.FTMS) ErgScanTarget.FTMS else ErgScanTarget.PM5) }

    private fun logDir(app: Application) = if (sessionMode) File(app.getExternalFilesDir(null), "sidecars") else ErgShare.logDir(app)

    private fun newRecorder(app: Application, src: ErgometerSource, name: String): ErgRecorder {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val file = if (sessionMode) File(logDir(app), "pending-erg-$stamp.erg-raw.jsonl.gz") else ErgShare.newLogFile(app, choice.name.lowercase(), stamp)
        val rec = ErgRecorder(file, ErgLogHeader(name, src.kind.name, (src.state.value as? ErgConnState.Connected)?.firmware, src.capabilities.value, SystemClock.elapsedRealtimeNanos(), System.currentTimeMillis(), appVersion(app)))
        logFile.value = file
        return rec
    }

    fun connect(device: ErgDeviceInfo?) {
        disconnect()
        scanner.stop()
        val app = getApplication<Application>()
        val src: ErgometerSource = when (choice) {
            ErgChoice.PM5 -> Pm5Source(app, device?.address ?: return, device.name)
            ErgChoice.FTMS -> FtmsRowerSource(app, device?.address ?: return, device.name)
            ErgChoice.DEMO_PM5 -> DemoPm5Source(viewModelScope)
            ErgChoice.DEMO_WATERROWER -> DemoWaterRowerSource(viewModelScope)
        }
        source = src
        live.value = ErgLive()
        val name = device?.name ?: choice.label
        deviceName = name
        val rec = newRecorder(app, src, name)
        recorder = rec
        // verzamelaars eerst (de stromen hebben geen replay), dan pas verbinden
        jobs += viewModelScope.launch(Dispatchers.Default, start = CoroutineStart.UNDISPATCHED) {
            src.rawPackets.collect { p -> val r = recorder; if (r != null) { r.write(p); live.update { l -> l.copy(rawPackets = r.packetCount) } } }
        }
        jobs += viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            src.state.collect { s ->
                state.value = s
                recorder?.note(SystemClock.elapsedRealtimeNanos(), "toestand: $s")
                if (s is ErgConnState.Connected && s.firmware != null) recorder?.info(SystemClock.elapsedRealtimeNanos(), "firmware", s.firmware)
            }
        }
        jobs += viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            src.capabilities.collect { c -> capabilities.value = c; recorder?.info(SystemClock.elapsedRealtimeNanos(), "capabilities", c.toString()) }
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
                synchronized(recentStrokeNanos) { recentStrokeNanos.add(e.stroke.phoneNanos); while (recentStrokeNanos.size > 30) recentStrokeNanos.removeAt(0) }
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

    /** Haken voor de opname van de Live-camera: de erg-log krijgt de naam van de opname en wordt bij het stoppen afgesloten. */
    val recordHooks = object : RecordHooks {
        override fun onStarted(name: String, sidecarDir: File) {
            val rec = recorder ?: return
            val target = File(sidecarDir, "$name.erg-raw.jsonl.gz")
            val ok = rec.renameTo(target)
            val t = SystemClock.elapsedRealtimeNanos()
            rec.info(t, "recording", name)
            rec.note(t, "opname gestart: $name (rower: ${rowerName.ifBlank { "-" }})")
            if (ok) logFile.value = target
            recording = true
        }

        override fun onFinished(name: String, ok: Boolean, sessionId: Long?) {
            val app = getApplication<Application>()
            val rec = recorder
            recording = false
            recordingEnded()
            if (rec != null) {
                val t = SystemClock.elapsedRealtimeNanos()
                rec.note(t, "opname gestopt: $name ok=$ok sessie=${sessionId ?: "-"}")
                // sessienaam = naam van de roeier (zelfde veld als elders)
                if (sessionId != null && rowerName.isNotBlank()) runCatching { kotlinx.coroutines.runBlocking { nl.roeicoach.data.SessionStore(app).rename(sessionId, rowerName) } }
                val finished = rec.file
                rec.close()
                var keep: File? = finished
                if (ok && sessionId != null) {
                    // het log naar de sessiemap, analyse en synchronisatie met de video-inpikken (stap D); het log blijft bij een mislukking staan naast het zijspoor
                    runCatching {
                        kotlinx.coroutines.runBlocking {
                            val store = nl.roeicoach.data.SessionStore(app)
                            val clock = runCatching { SidecarReader.readGpsOnly(File(finished.parentFile, "$name.roei.json")).clock }.getOrNull()
                            val kind = source?.kind ?: nl.roeicoach.core.erg.ErgDeviceKind.PM5
                            store.attachErg(sessionId, finished, clock, kind, deviceName, (source?.state?.value as? ErgConnState.Connected)?.firmware ?: processorFirmware())
                            store.session(sessionId)?.let { e -> keep = store.ergFileOfAsFile(e) }
                        }
                    }.onFailure { android.util.Log.e("RoeiCoach", "erg-log aan sessie koppelen mislukt", it) }
                }
                if (ok) lastRecordingLog.value = keep else finished.delete()
                // nieuwe tijdelijke log voor een volgende opname, zolang de verbinding er is
                val src = source
                if (src != null && src.state.value !is ErgConnState.Idle) { recorder = newRecorder(app, src, deviceName) } else recorder = null
            }
        }
    }

    /**
     * Het bestand dat "Ruwe data delen" moet delen: een geldige gzip-kopie van de lopende log (het lopende lid wordt afgesloten, de opname schrijft door), of de laatst afgesloten
     * opnamelog. Null als er niets is.
     */
    fun shareableLog(): File? {
        val app = getApplication<Application>()
        val rec = recorder
        if (rec != null && rec.packetCount > 0) {
            val target = File(File(ErgShare.logDir(app), "share"), rec.file.name.removePrefix("pending-erg-").let { "ruwe-data-$it" })
            if (rec.snapshotTo(target)) return target
        }
        return lastRecordingLog.value ?: ErgShare.latestLog(app)
    }

    private fun processorFirmware(): String? = null

    /** Alleen demo: laat de verbinding 4 s wegvallen om de weergave te testen. */
    fun simulateLoss() { (source as? DemoErgSource)?.simulateConnectionLoss(SystemClock.elapsedRealtimeNanos(), 4_000_000_000L) }

    fun disconnect() = stop(sync = false)

    private fun stop(sync: Boolean) {
        val s = source; val r = recorder; val j = ArrayList(jobs)
        source = null; recorder = null; jobs.clear()
        s?.disconnect()
        val finish = {
            j.forEach { it.cancel() }
            r?.let { rr ->
                val f = rr.file
                rr.close()
                // een tijdelijke log zonder opname eraan hoort nergens bij
                if (f.name.startsWith("pending-erg-")) f.delete()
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
