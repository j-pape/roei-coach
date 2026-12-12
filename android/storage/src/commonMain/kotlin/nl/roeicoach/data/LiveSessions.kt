package nl.roeicoach.data

import nl.roeicoach.analysis.AnalysisResult
import nl.roeicoach.analysis.AutoFoot
import nl.roeicoach.analysis.RawExtraction
import nl.roeicoach.analysis.Timing
import nl.roeicoach.core.AnalysisMode
import nl.roeicoach.core.DEFAULT_PARAMS
import nl.roeicoach.core.EventDefinition
import nl.roeicoach.core.Roi
import nl.roeicoach.core.withEventDefinition
import nl.roeicoach.live.SidecarData
import nl.roeicoach.video.VideoInfo

/** From a live recording to a session (common for Android and iOS; Android's `SessionRecorder` and `SessionReanalysis` use the same functions). */
object LiveSessions {
    /** Turns a read live sidecar into a raw extraction: the raw frames go through the calculation core as if they were a recorded video. */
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

    /** The live result of a recording (not yet analysed with the heavy model) and the settings it was computed with; GPS from the sidecar is added. Runs the calculation core. */
    fun liveResult(d: SidecarData, videoName: String, fps: Double, eventDefinition: EventDefinition): Pair<AnalysisResult, SessionSettings> {
        val raw = rawFromSidecar(d, fps)
        val params = DEFAULT_PARAMS.withEventDefinition(eventDefinition)
        val settings = SessionSettings(params.strokes.method, AnalysisMode.Offline, "CPU", true, params.strokes.eventDefinition)
        var r = AnalysisResult.compute(videoName, raw, params, settings.mode)
        if (d.gps.isNotEmpty()) r = r.withGps(d.gps)
        return r to settings
    }

    /** Start frame and start time of the heavy analysis of a live recording: the follow frame of the first image with a rower, otherwise the tap frame of the recording. */
    fun startOf(raw: RawExtraction): Pair<Roi, Double> {
        val f = raw.frames.firstOrNull { it.persons.isNotEmpty() && !it.rois.isNullOrEmpty() }
        val roi = f?.rois?.firstOrNull()?.roi
        return if (f != null && roi != null) roi to f.timeSec else raw.initialRoi to raw.startSec
    }
}
