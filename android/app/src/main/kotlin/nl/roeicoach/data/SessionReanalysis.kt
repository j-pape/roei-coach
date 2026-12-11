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
 * The heavy after-the-fact analysis of a saved live recording (Live or Ergometer mode, `analysisState = pending`): the same analysis as in the gallery
 * ([VideoAnalyzer], heavy pose model) on the saved video, with the follow frame of the live recording as the start frame. GPS comes from the session's raw file.
 */
object SessionReanalysis {
    /** Start frame and start time from the live result: the follow frame of the first image with a rower, otherwise the tap frame of the recording. */
    fun startOf(raw: RawExtraction): Pair<Roi, Double> {
        val f = raw.frames.firstOrNull { it.persons.isNotEmpty() && !it.rois.isNullOrEmpty() }
        val roi = f?.rois?.firstOrNull()?.roi
        return if (f != null && roi != null) roi to f.timeSec else raw.initialRoi to raw.startSec
    }

    /** Can the session's video still be opened (deleted or permission expired = no)? */
    fun videoAvailable(context: Context, e: SessionEntity): Boolean = try {
        context.contentResolver.openFileDescriptor(Uri.parse(e.videoUri), "r")?.use { true } ?: false
    } catch (_: Exception) {
        false
    }

    /** Runs the analysis (heavy work: not on the main thread) and returns the result; saving is done by [SessionStore.replaceResult]. */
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
