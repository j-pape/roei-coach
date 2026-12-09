package nl.roeicoach.sessions

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nl.roeicoach.data.OpenedSession
import nl.roeicoach.data.SessionReanalysis
import nl.roeicoach.data.SessionAnalytics
import nl.roeicoach.data.SessionEntity
import nl.roeicoach.data.SessionStore
import nl.roeicoach.gallery.GalleryViewModel
import java.io.File
import nl.roeicoach.shared.resources.Res
import nl.roeicoach.shared.resources.ov_share_chooser
import nl.roeicoach.shared.resources.session_analyse_failed
import nl.roeicoach.shared.resources.session_analyse_novideo
import nl.roeicoach.data.openDrone

enum class OdMode { Mean, Selected, All }

/** Voortgang van de analyse achteraf van een opgeslagen live-opname (zie [SessionsViewModel.analyse]). */
class Reanalysis(val sessionId: Long, val done: Int, val total: Int, val startMs: Long)

/** Stand van de analyse-stand: sessielijst, het geopende overzicht, de keuzes in de grafieken en het delen van het rapport. */
class SessionsViewModel(app: Application) : AndroidViewModel(app) {
    val store = SessionStore(app)
    var open by mutableStateOf(false)
    val sessions: StateFlow<List<SessionEntity>> = store.observe().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    var current by mutableStateOf<OpenedSession?>(null)
        private set

    // ---- analyse achteraf van een opgeslagen live-opname ----
    /** Loopt er een analyse achteraf, dan de voortgang; anders null. */
    var reanalysis by mutableStateOf<Reanalysis?>(null)
        private set
    /** Melding na een mislukte of onmogelijke analyse (tekst-id), of null. */
    var analyseMessage by mutableStateOf<org.jetbrains.compose.resources.StringResource?>(null)
    /** De geopende sessie die nog niet geanalyseerd is (scherm met de knop "Analyseer"), of null. */
    var pendingOpen by mutableStateOf<SessionEntity?>(null)
    private var analyseJob: Job? = null

    /**
     * Analyseert de opgeslagen video van een sessie met het zware model en vervangt het live-resultaat. Zonder video (verwijderd of rechten vervallen) volgt een melding en blijft
     * de sessie ongewijzigd. Daarna opent het overzicht van de sessie.
     */
    fun analyse(id: Long) {
        if (reanalysis != null) return
        analyseMessage = null
        analyseJob = viewModelScope.launch {
            val app = getApplication<Application>()
            val e = store.session(id)
            if (e == null) { analyseMessage = Res.string.session_analyse_failed; return@launch }
            if (!SessionReanalysis.videoAvailable(app, e)) { analyseMessage = Res.string.session_analyse_novideo; pendingOpen = null; return@launch }
            val startMs = SystemClock.elapsedRealtime()
            reanalysis = Reanalysis(id, 0, 1, startMs)
            try {
                val (result, settings) = withContext(Dispatchers.Default) {
                    SessionReanalysis.run(app, store, e) { done, total ->
                        val cur = reanalysis
                        if (cur != null && (done == total || done % 5 == 0)) reanalysis = Reanalysis(id, done, total, startMs)
                    }
                }
                store.replaceResult(id, result, settings)
                Log.i(TAG, "SESSION_REANALYSED id=$id strokes=${result.strokeList.size} ms=${SystemClock.elapsedRealtime() - startMs}")
                pendingOpen = null
                reanalysis = null
                openSession(id)
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                Log.e(TAG, "analyse achteraf mislukt", t)
                analyseMessage = Res.string.session_analyse_failed
            } finally {
                reanalysis = null
            }
        }
    }

    /** Breekt de analyse achteraf af; de sessie blijft zoals ze was ("nog niet geanalyseerd"). */
    fun cancelAnalysis() { analyseJob?.cancel(); reanalysis = null }
    var loading by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    /** Gekozen haal (index) of null = het gemiddelde. */
    var selectedStroke by mutableStateOf<Int?>(null)
    var odMode by mutableStateOf(OdMode.Mean)
    var odShowRef by mutableStateOf(false)
    /** Referentie voor web, tabel en O-diagram: een andere sessie (id) of null = het gemiddelde van deze sessie. */
    var refId by mutableStateOf<Long?>(null)
    var extraIds by mutableStateOf<Set<Long>>(emptySet())
    var playing by mutableStateOf(false)
    /** Debug: maak na het openen meteen het PDF-rapport (intent `debug_session_report`). */
    var debugReport = false
    var reportBusy by mutableStateOf(false)
        private set
    var reportFailed by mutableStateOf(false)
    /** Laatste meting van het heropenen (ms lezen + rekenkern), voor de log en de tests op het toestel. */
    var lastOpenMs = 0L
        private set

    fun reference(id: Long?): Reference? = if (id == null) null else sessions.value.firstOrNull { it.id == id }?.asReference()

    fun openSession(id: Long, stroke: Int? = null) {
        loading = true; failed = false; current = null; selectedStroke = stroke; refId = null; extraIds = emptySet(); odMode = if (stroke != null) OdMode.Selected else OdMode.Mean; odShowRef = false
        viewModelScope.launch {
            val t0 = SystemClock.elapsedRealtime()
            try {
                val o = store.open(id)
                lastOpenMs = SystemClock.elapsedRealtime() - t0
                if (o == null) failed = true else { current = o; Log.i(TAG, "SESSION_OPENED id=$id strokes=${o.result.strokeList.size} ms=$lastOpenMs coreMs=${o.result.coreMs} extractMs=${o.result.raw.elapsedMs}") }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.e(TAG, "sessie openen mislukt", e)
                failed = true
            } finally {
                loading = false
            }
        }
    }

    /** Opent een drone-sessie (bovenaanzicht) in het droneresultaat, zonder de video opnieuw te decoderen (`drone.json.gz`). */
    fun openDrone(gallery: GalleryViewModel, id: Long) {
        viewModelScope.launch {
            try {
                val t0 = SystemClock.elapsedRealtime()
                val (e, o) = store.openDrone(id) ?: return@launch
                gallery.showDrone(Uri.parse(e.videoUri), o, id)
                gallery.galleryOpen = true
                Log.i(TAG, "SESSION_OPENED id=$id drone ms=${SystemClock.elapsedRealtime() - t0} precheck=${o.result.precheck.level}")
            } catch (e: CancellationException) { throw e } catch (e: Throwable) { Log.e(TAG, "dronesessie openen mislukt", e); failed = true }
        }
    }

    /** Opent de ploeganalyse van een ploegsessie (de sessie van de slag met boatType) in het ploegscherm. */
    fun openCrew(gallery: GalleryViewModel, id: Long) {
        viewModelScope.launch {
            try {
                val c = store.openCrew(id) ?: return@launch
                gallery.showCrew(Uri.parse(c.entity.videoUri), c.crew, id, c.entity.boatType ?: "")
                gallery.galleryOpen = true
            } catch (e: CancellationException) { throw e } catch (e: Throwable) { Log.e(TAG, "ploegsessie openen mislukt", e) }
        }
    }

    /** Verwijdert alle bewaarde analyses (de video's blijven staan). */
    fun deleteAll() = viewModelScope.launch { store.deleteAll(); closeSession(); refId = null }

    fun closeSession() { current = null; failed = false; playing = false; selectedStroke = null; pendingOpen = null }

    fun rename(id: Long, name: String) = viewModelScope.launch {
        store.rename(id, name)
        current?.let { if (it.entity.id == id) current = OpenedSession(it.entity.copy(name = name.trim().ifEmpty { null }), it.result, it.derived) }
    }

    /** Neemt een haal mee in het gemiddelde of sluit hem uit (alleen halen die in aanmerking komen); bewaart de keuze bij de sessie. */
    fun toggleInMean(index: Int) {
        val o = current ?: return
        val d = o.derived
        if (index !in d.selection.eligibleIndices) return
        val now = d.selection.indices.toSet()
        applySelection(o, (if (index in now) now - index else now + index).sorted())
    }

    /** Terug naar de automatische keuze (de 5 meest consistente halen). */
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
        if (current?.entity?.id == id) closeSession()
        if (refId == id) refId = null
        extraIds = extraIds - id
    }

    /** Kan de app de video van deze sessie nog openen (de toestemming van de photo picker vervalt soms)? */
    fun videoAvailable(e: SessionEntity): Boolean = try {
        getApplication<Application>().contentResolver.openFileDescriptor(Uri.parse(e.videoUri), "r")?.use { true } ?: false
    } catch (_: Exception) {
        false
    }

    /** Opent het afspeelscherm op de gekozen haal met "haal herhalen" aan. */
    fun play(gallery: GalleryViewModel, stroke: Int) {
        val o = current ?: return
        gallery.ergManualSaver = { id, ms -> viewModelScope.launch { store.setErgManual(id, ms) } }
        gallery.showResult(Uri.parse(o.entity.videoUri), o.result, stroke)
        playing = true
    }

    /** Opent de speler op videotijd `sec` (pauze), voor "toon moment" bij een erg-bevinding. */
    fun playAt(gallery: GalleryViewModel, sec: Double) {
        val o = current ?: return
        gallery.ergManualSaver = { id, ms -> viewModelScope.launch { store.setErgManual(id, ms) } }
        gallery.initialSeekSec = sec.coerceAtLeast(0.0)
        gallery.showResult(Uri.parse(o.entity.videoUri), o.result, -1)
        playing = true
    }

    /** Alleen debug (`--es debug_session_play 1`): speelt de net geopende sessie af zodra ze geladen is (voor de tests op de emulator zonder tikken). */
    fun debugAutoPlay(gallery: GalleryViewModel) {
        viewModelScope.launch {
            var waited = 0
            while (current == null && waited < 240) { kotlinx.coroutines.delay(500); waited++ }
            if (current != null) play(gallery, -1)
        }
    }

    fun stopPlaying(gallery: GalleryViewModel) { gallery.reset(); playing = false }

    /** Maakt het PDF-rapport van de geopende sessie en opent het deelmenu. */
    fun shareReport(texts: Texts) {
        val o = current ?: return
        if (reportBusy) return
        reportBusy = true; reportFailed = false
        val app = getApplication<Application>()
        val sel = selectedStroke
        val ref = reference(refId)
        val extras = extraIds.mapNotNull { reference(it) }
        viewModelScope.launch {
            try {
                val file = withContext(Dispatchers.Default) {
                    val dir = File(app.cacheDir, "shared").apply { mkdirs() }
                    val base = o.entity.displayName().replace(Regex("[^A-Za-z0-9_-]"), "_")
                    val f = File(dir, "$base-rapport.pdf")
                    // erg-sectie: stilstaande beelden uit de video van de sessie (alleen bij een sessie met ergometer)
                    val frames = if (o.result.erg != null) MediaFrameProvider(app, o.entity.videoUri) else null
                    try { ReportPdf.write(f, o, sel, ref, extras, texts, ergFrames = frames) } finally { frames?.close() }
                    if (app.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0) f.copyTo(File(app.getExternalFilesDir(null), "$base-rapport.pdf"), true)
                    f
                }
                val uri = FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file)
                val send = Intent(Intent.ACTION_SEND).apply { type = "application/pdf"; putExtra(Intent.EXTRA_STREAM, uri); clipData = android.content.ClipData.newRawUri("", uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                val chooser = Intent.createChooser(send, texts.s(Res.string.ov_share_chooser)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                app.startActivity(chooser)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.e(TAG, "rapport maken mislukt", e)
                reportFailed = true
            } finally {
                reportBusy = false
            }
        }
    }

    companion object { const val TAG = "RoeiCoach" }
}
