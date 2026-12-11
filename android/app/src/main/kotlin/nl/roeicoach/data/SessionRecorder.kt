package nl.roeicoach.data

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import nl.roeicoach.analysis.AnalysisResult
import nl.roeicoach.analysis.AutoFoot
import nl.roeicoach.analysis.RawExtraction
import nl.roeicoach.analysis.Timing
import nl.roeicoach.analysis.VideoAnalyzer
import nl.roeicoach.core.AnalysisMode
import nl.roeicoach.core.Roi
import nl.roeicoach.core.withEventDefinition
import nl.roeicoach.live.SidecarData
import nl.roeicoach.video.VideoInfo

/** Turns a read live sidecar into a session: the raw frames go through the calculation core (recorded video, so without the live view's window) and are saved. */
object SessionRecorder {
    const val SOURCE_GALLERY = "gallery"
    const val SOURCE_LIVE = "live"

    fun rawFromSidecar(d: SidecarData, fps: Double, mime: String = "video/avc"): RawExtraction {
        val frames = d.frames
        val seed = d.footSeedPx
        val auto = d.footMode == "auto" || d.footMode == "late"
        val timing = Timing(0, 0, 0, 0, null, null, false, "CPU", 0.0, 0.0, 0.0, 0.0)
        val tap = d.rowerTap
        val roi = if (tap != null) Roi((tap.x - 0.1).coerceIn(0.0, 0.8), (tap.y - 0.1).coerceIn(0.0, 0.8), 0.2, 0.2) else Roi(0.0, 0.0, 1.0, 1.0)
        return RawExtraction(
            VideoInfo(d.width, d.height, d.rotation, d.durationSec, mime, fps), fps, frames, roi, 0, frames.count { it.persons.isNotEmpty() }, frames.firstOrNull()?.timeSec ?: 0.0,
            d.width, d.height, 0, 0, 0, 0, timing, null,
            footTapPx = seed, footAuto = auto, autoReseeds = 0,
            tapLabel = if (auto) (if (d.footMode == "late") "tap-late" else "tap-auto") else null,
            tapScale = if (auto && d.footMode != "late") AutoFoot.AUTO_CONFIDENCE_SCALE else 1.0,
        )
    }

    /** Saves the live recording as a session (from the sidecar); returns the session id. Runs the calculation core, so not on the main thread. */
    suspend fun saveLive(context: Context, d: SidecarData, videoName: String, videoUri: String, fps: Double): Long {
        val raw = rawFromSidecar(d, fps)
        val params = VideoAnalyzer.PARAMS.withEventDefinition(nl.roeicoach.ui.AppSettings.get(context).eventDefinition)
        val settings = SessionSettings(params.strokes.method, AnalysisMode.Offline, "CPU", true, params.strokes.eventDefinition)
        var r = AnalysisResult.compute(videoName, raw, params, settings.mode)
        if (d.gps.isNotEmpty()) r = r.withGps(d.gps)
        // since 0.8.0 this is only the live result (full model, 15 fps): the session is marked "not yet analysed" until the heavy analysis has run on the video
        return SessionStore(context).save(r, videoUri, SOURCE_LIVE, settings, thumbnail(context, Uri.parse(videoUri), 1.0), analysisState = ANALYSIS_PENDING)
    }

    /** Thumbnail (long side 320 px) from the video at `timeSec`; null if the video cannot be opened. */
    fun thumbnail(context: Context, uri: Uri, timeSec: Double): Bitmap? {
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(context, uri)
            mmr.getScaledFrameAtTime((timeSec * 1e6).toLong(), MediaMetadataRetriever.OPTION_CLOSEST, 320, 320)
        } catch (_: Exception) {
            null
        } finally {
            runCatching { mmr.release() }
        }
    }
}
