package nl.roeicoach.data

import android.content.Context
import android.net.Uri
import nl.roeicoach.analysis.AnalysisResult
import nl.roeicoach.analysis.RawExtraction
import nl.roeicoach.analysis.VideoAnalyzer
import nl.roeicoach.core.AnalysisMode
import nl.roeicoach.core.Roi
import nl.roeicoach.core.withEventDefinition

/**
 * De zware analyse achteraf van een opgeslagen live-opname (Live of Ergometer-stand, `analysisState = pending`): dezelfde analyse als in de galerij
 * ([VideoAnalyzer], zwaar pose-model) op de opgeslagen video, met als startkader het volgkader van de live-opname. GPS komt uit het ruwe bestand van de sessie.
 */
object SessionReanalysis {
    /** Startkader en starttijd uit het live-resultaat: het volgkader van het eerste beeld met een roeier, anders het tikkader van de opname. */
    fun startOf(raw: RawExtraction): Pair<Roi, Double> {
        val f = raw.frames.firstOrNull { it.persons.isNotEmpty() && !it.rois.isNullOrEmpty() }
        val roi = f?.rois?.firstOrNull()?.roi
        return if (f != null && roi != null) roi to f.timeSec else raw.initialRoi to raw.startSec
    }

    /** Is de video van de sessie nog te openen (verwijderd of rechten vervallen = nee)? */
    fun videoAvailable(context: Context, e: SessionEntity): Boolean = try {
        context.contentResolver.openFileDescriptor(Uri.parse(e.videoUri), "r")?.use { true } ?: false
    } catch (_: Exception) {
        false
    }

    /** Draait de analyse (zwaar werk: niet op de hoofdthread) en geeft het resultaat; bewaren doet [SessionStore.replaceResult]. */
    suspend fun run(context: Context, store: SessionStore, e: SessionEntity, onProgress: (done: Int, total: Int) -> Unit): Pair<AnalysisResult, SessionSettings> {
        val bundle = RawStore.read(store.fileSystem, store.fileOf(e))
        val (roi, startSec) = startOf(bundle.raw)
        val uri = Uri.parse(e.videoUri)
        val useGpu = nl.roeicoach.ui.AppSettings.get(context).useGpu
        val raw = VideoAnalyzer.extract(context, uri, roi, startSec, preferGpu = useGpu, footTap = null, hullTracking = true, autoFoot = true, onProgress = onProgress)
        val params = VideoAnalyzer.PARAMS.withEventDefinition(nl.roeicoach.ui.AppSettings.get(context).eventDefinition)
        val mode = AnalysisMode.Live
        var r = AnalysisResult.compute(e.videoName, raw, params, mode)
        if (bundle.gps.isNotEmpty()) r = r.withGps(bundle.gps)
        return r to SessionSettings(params.strokes.method, mode, if (useGpu) "GPU" else "CPU", true, params.strokes.eventDefinition)
    }

}
