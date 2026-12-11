package nl.roeicoach.sessions

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nl.roeicoach.analysis.AnalysisResult
import nl.roeicoach.data.OpenedSession
import nl.roeicoach.data.SessionAnalytics
import nl.roeicoach.data.SessionEntity
import nl.roeicoach.data.SessionSettings
import nl.roeicoach.data.SessionStore
import nl.roeicoach.gallery.GalleryViewModel
import nl.roeicoach.shared.resources.Res
import nl.roeicoach.shared.resources.session_analyse_failed
import nl.roeicoach.shared.resources.session_analyse_novideo
import nl.roeicoach.ui.elapsedMs
import nl.roeicoach.ui.logError
import nl.roeicoach.ui.logInfo

enum class OdMode { Mean, Selected, All }

/** Progress of the after-the-fact analysis of a saved live recording (see [SessionsViewModel.analyse]). */
class Reanalysis(val sessionId: Long, val done: Int, val total: Int, val startMs: Long)

/**
 * What the platform supplies for the sessions (phase 9b-6). Android: Media3, MediaPipe, PdfDocument and FileProvider as before (`AndroidSessionsHost` in :app).
 * iOS: nothing for now (opening videos, re-analysing, pdf and sharing come in 9c-1 to 9c-3); the screens then block those buttons.
 */
interface SessionsHost {
    /** Can the app still open the video behind this URI (the photo picker permission sometimes expires)? */
    fun videoAvailable(videoUri: String): Boolean

    /** Can a session be re-analysed (decode the video and MediaPipe)? */
    val canReanalyse: Boolean

    /** Analyses the saved video of a session with the heavy model; returns the result and the settings. */
    suspend fun reanalyse(store: SessionStore, e: SessionEntity, onProgress: (done: Int, total: Int) -> Unit): Pair<AnalysisResult, SessionSettings>

    /** Can the PDF report be created and shared? */
    val canShareReport: Boolean

    /** Creates the PDF report and opens the share menu; throws an error if it fails. */
    suspend fun shareReport(o: OpenedSession, selected: Int?, ref: Reference?, extras: List<Reference>, texts: Texts)

    /** Opens a drone session (top view); false if that is not possible on this platform. */
    suspend fun openDrone(store: SessionStore, gallery: GalleryViewModel, id: Long): Boolean

    /** After deleting one or all sessions: the platform can clean up its own files (iOS: the session's video copy). Android: nothing. */
    suspend fun afterDelete(store: SessionStore) {}
}

/** State of the analysis screen: session list, the opened overview, the choices in the charts and the sharing of the report. */
class SessionsViewModel(val store: SessionStore, val host: SessionsHost, val appVersion: String = "") : ViewModel() {
    var open by mutableStateOf(false)
    val sessions: StateFlow<List<SessionEntity>> = store.observe().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    var current by mutableStateOf<OpenedSession?>(null)
        private set

    // ---- after-the-fact analysis of a saved live recording ----
    /** If an after-the-fact analysis is running, its progress; otherwise null. */
    var reanalysis by mutableStateOf<Reanalysis?>(null)
        private set
    /** Message after a failed or impossible analysis (text id), or null. */
    var analyseMessage by mutableStateOf<org.jetbrains.compose.resources.StringResource?>(null)
    /** The opened session that has not been analysed yet (screen with the "Analyseer" button), or null. */
    var pendingOpen by mutableStateOf<SessionEntity?>(null)
    private var analyseJob: Job? = null

    /**
     * Analyses the saved video of a session with the heavy model and replaces the live result. Without a video (deleted or permission expired) a message follows and
     * the session stays unchanged. Afterwards the overview of the session opens.
     */
    fun analyse(id: Long) {
        if (reanalysis != null) return
        analyseMessage = null
        analyseJob = viewModelScope.launch {
            val e = store.session(id)
            if (e == null) { analyseMessage = Res.string.session_analyse_failed; return@launch }
            if (!host.canReanalyse || !host.videoAvailable(e.videoUri)) { analyseMessage = Res.string.session_analyse_novideo; pendingOpen = null; return@launch }
            val startMs = elapsedMs()
            reanalysis = Reanalysis(id, 0, 1, startMs)
            try {
                val (result, settings) = withContext(Dispatchers.Default) {
                    host.reanalyse(store, e) { done, total ->
                        val cur = reanalysis
                        if (cur != null && (done == total || done % 5 == 0)) reanalysis = Reanalysis(id, done, total, startMs)
                    }
                }
                store.replaceResult(id, result, settings)
                logInfo(TAG, "SESSION_REANALYSED id=$id strokes=${result.strokeList.size} ms=${elapsedMs() - startMs}")
                pendingOpen = null
                reanalysis = null
                openSession(id)
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                logError(TAG, "after-the-fact analysis failed", t)
                analyseMessage = Res.string.session_analyse_failed
            } finally {
                reanalysis = null
            }
        }
    }

    /** Aborts the after-the-fact analysis; the session stays as it was ("not analysed yet"). */
    fun cancelAnalysis() { analyseJob?.cancel(); reanalysis = null }
    var loading by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    /** Chosen stroke (index) or null = the average. */
    var selectedStroke by mutableStateOf<Int?>(null)
    var odMode by mutableStateOf(OdMode.Mean)
    var odShowRef by mutableStateOf(false)
    /** Reference for web, table and O-diagram: another session (id) or null = the average of this session. */
    var refId by mutableStateOf<Long?>(null)
    var extraIds by mutableStateOf<Set<Long>>(emptySet())
    var playing by mutableStateOf(false)
    /** Debug: create the PDF report right after opening (intent `debug_session_report`). */
    var debugReport = false
    var reportBusy by mutableStateOf(false)
        private set
    var reportFailed by mutableStateOf(false)
    /** Last measurement of the reopening (ms reading + calculation core), for the log and the tests on the device. */
    var lastOpenMs = 0L
        private set

    fun reference(id: Long?): Reference? = if (id == null) null else sessions.value.firstOrNull { it.id == id }?.asReference()

    fun openSession(id: Long, stroke: Int? = null) {
        loading = true; failed = false; current = null; selectedStroke = stroke; refId = null; extraIds = emptySet(); odMode = if (stroke != null) OdMode.Selected else OdMode.Mean; odShowRef = false
        viewModelScope.launch {
            val t0 = elapsedMs()
            try {
                val o = store.open(id)
                lastOpenMs = elapsedMs() - t0
                if (o == null) failed = true else { current = o; logInfo(TAG, "SESSION_OPENED id=$id strokes=${o.result.strokeList.size} ms=$lastOpenMs coreMs=${o.result.coreMs} extractMs=${o.result.raw.elapsedMs}") }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                logError(TAG, "opening session failed", e)
                failed = true
            } finally {
                loading = false
            }
        }
    }

    /** Opens a drone session (top view) in the drone result, without decoding the video again (`drone.json.gz`). */
    fun openDrone(gallery: GalleryViewModel, id: Long) {
        viewModelScope.launch {
            try {
                val t0 = elapsedMs()
                if (host.openDrone(store, gallery, id)) logInfo(TAG, "SESSION_OPENED id=$id drone ms=${elapsedMs() - t0}")
            } catch (e: CancellationException) { throw e } catch (e: Throwable) { logError(TAG, "opening drone session failed", e); failed = true }
        }
    }

    /** Opens the crew analysis of a crew session (the session of the stroke seat with boatType) in the crew screen. */
    fun openCrew(gallery: GalleryViewModel, id: Long) {
        viewModelScope.launch {
            try {
                val c = store.openCrew(id) ?: return@launch
                gallery.showCrew(c.entity.videoUri, c.crew, id, c.entity.boatType ?: "")
                gallery.galleryOpen = true
            } catch (e: CancellationException) { throw e } catch (e: Throwable) { logError(TAG, "opening crew session failed", e) }
        }
    }

    /** Deletes all saved analyses (the videos remain). */
    fun deleteAll() = viewModelScope.launch { store.deleteAll(); host.afterDelete(store); closeSession(); refId = null }

    fun closeSession() { current = null; failed = false; playing = false; selectedStroke = null; pendingOpen = null }

    fun rename(id: Long, name: String) = viewModelScope.launch {
        store.rename(id, name)
        current?.let { if (it.entity.id == id) current = OpenedSession(it.entity.copy(name = name.trim().ifEmpty { null }), it.result, it.derived) }
    }

    /** Includes a stroke in the average or excludes it (only strokes that qualify); saves the choice with the session. */
    fun toggleInMean(index: Int) {
        val o = current ?: return
        val d = o.derived
        if (index !in d.selection.eligibleIndices) return
        val now = d.selection.indices.toSet()
        applySelection(o, (if (index in now) now - index else now + index).sorted())
    }

    /** Back to the automatic choice (the 5 most consistent strokes). */
    fun resetSelection() { current?.let { applySelection(it, null) } }

    private fun applySelection(o: OpenedSession, manual: List<Int>?) {
        val nd = SessionAnalytics.derive(o.result, o.entity.riderHeightCm, manual)
        current = OpenedSession(o.entity.copy(selectionJson = manual?.let { nl.roeicoach.data.SessionJson.selection(it) }), o.result, nd)
        viewModelScope.launch { store.setSelection(o.entity.id, manual, nd) }
    }

    fun setHeight(id: Long, cm: Int?) = viewModelScope.launch {
        store.setRiderHeight(id, cm)
        current?.let { if (it.entity.id == id) current = OpenedSession(it.entity.copy(riderHeightCm = cm), it.result, SessionAnalytics.derive(it.result, cm, nl.roeicoach.data.SessionJson.selectionFrom(it.entity.selectionJson))) }
    }

    fun delete(id: Long) = viewModelScope.launch {
        store.delete(id)
        host.afterDelete(store)
        if (current?.entity?.id == id) closeSession()
        if (refId == id) refId = null
        extraIds = extraIds - id
    }

    /** Can the app still open the video of this session (the photo picker permission sometimes expires)? */
    fun videoAvailable(e: SessionEntity): Boolean = host.videoAvailable(e.videoUri)

    /** Opens the playback screen on the chosen stroke with "repeat stroke" on. */
    fun play(gallery: GalleryViewModel, stroke: Int) {
        val o = current ?: return
        gallery.ergManualSaver = { id, ms -> viewModelScope.launch { store.setErgManual(id, ms) } }
        gallery.showResult(o.entity.videoUri, o.result, stroke)
        playing = true
    }

    /** Opens the player at video time `sec` (paused), for "show moment" on an erg finding. */
    fun playAt(gallery: GalleryViewModel, sec: Double) {
        val o = current ?: return
        gallery.ergManualSaver = { id, ms -> viewModelScope.launch { store.setErgManual(id, ms) } }
        gallery.initialSeekSec = sec.coerceAtLeast(0.0)
        gallery.showResult(o.entity.videoUri, o.result, -1)
        playing = true
    }

    /** Debug only (`--es debug_session_play 1`): plays the just-opened session as soon as it is loaded (for the tests on the emulator without taps). */
    fun debugAutoPlay(gallery: GalleryViewModel) {
        viewModelScope.launch {
            var waited = 0
            while (current == null && waited < 240) { kotlinx.coroutines.delay(500); waited++ }
            if (current != null) play(gallery, -1)
        }
    }

    fun stopPlaying(gallery: GalleryViewModel) { gallery.reset(); playing = false }

    /** Creates the PDF report of the opened session and opens the share menu. */
    fun shareReport(texts: Texts) {
        val o = current ?: return
        if (reportBusy) return
        reportBusy = true; reportFailed = false
        val sel = selectedStroke
        val ref = reference(refId)
        val extras = extraIds.mapNotNull { reference(it) }
        viewModelScope.launch {
            try {
                host.shareReport(o, sel, ref, extras, texts)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                logError(TAG, "creating report failed", e)
                reportFailed = true
            } finally {
                reportBusy = false
            }
        }
    }

    companion object { const val TAG = "RoeiCoach" }
}
