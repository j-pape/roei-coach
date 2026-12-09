package nl.roeicoach.analysis

import nl.roeicoach.ui.str
import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Build
import nl.roeicoach.BuildConfig
import nl.roeicoach.core.BoatKind
import nl.roeicoach.core.Pt
import nl.roeicoach.core.displayLeg
import nl.roeicoach.core.sideIndices
import java.util.Locale
import nl.roeicoach.shared.resources.Res
import nl.roeicoach.shared.resources.event_def_blade
import nl.roeicoach.shared.resources.event_def_hand
import nl.roeicoach.shared.resources.info_app
import nl.roeicoach.shared.resources.info_boat_measured
import nl.roeicoach.shared.resources.info_boat_note
import nl.roeicoach.shared.resources.info_boat_sources
import nl.roeicoach.shared.resources.info_boat_strokes
import nl.roeicoach.shared.resources.info_decoder
import nl.roeicoach.shared.resources.info_device
import nl.roeicoach.shared.resources.info_fallback
import nl.roeicoach.shared.resources.info_frames
import nl.roeicoach.shared.resources.info_h_app
import nl.roeicoach.shared.resources.info_h_boat
import nl.roeicoach.shared.resources.info_h_pipeline
import nl.roeicoach.shared.resources.info_h_result
import nl.roeicoach.shared.resources.info_h_video
import nl.roeicoach.shared.resources.info_hardware
import nl.roeicoach.shared.resources.info_hull_time
import nl.roeicoach.shared.resources.info_legs
import nl.roeicoach.shared.resources.info_model
import nl.roeicoach.shared.resources.info_reliable
import nl.roeicoach.shared.resources.info_result
import nl.roeicoach.shared.resources.info_size
import nl.roeicoach.shared.resources.info_software
import nl.roeicoach.shared.resources.info_tap
import nl.roeicoach.shared.resources.info_tap_none
import nl.roeicoach.shared.resources.info_time
import nl.roeicoach.shared.resources.info_time_split
import nl.roeicoach.shared.resources.info_video

/** Tellingen van het getekende been: uit het beenmodel of terugval op de gemeten knie en enkel (frames met roeier). */
class LegCounts(val model: Int, val fallback: Int)

fun AnalysisResult.legCounts(): LegCounts {
    val tr = track ?: return LegCounts(0, 0)
    val lm = legs ?: return LegCounts(0, 0)
    val idx = sideIndices(tr.side)
    var model = 0
    var fb = 0
    for ((i, f) in frames.withIndex()) {
        val p = f.persons.firstOrNull()?.smoothed ?: continue
        val hip = Pt(p[idx.hip].x * video.width, p[idx.hip].y * video.height)
        if (displayLeg(lm, i, hip, tr.direction, f.timeSec) != null) model++ else fb++
    }
    return LegCounts(model, fb)
}

/** Aandeel beelden (0..1) waarin het voetpunt van het beenmodel uit de romp, het getikte bootpunt of het heupgemiddelde komt (`LegModel.ref`). */
class RefShares(val hull: Double, val tap: Double, val hipMean: Double)

fun AnalysisResult.refShares(): RefShares {
    val lm = legs ?: return RefShares(0.0, 0.0, 0.0)
    var h = 0; var t = 0; var m = 0
    for (r in lm.ref) when (r) { BoatKind.Hull -> h++; BoatKind.Tap -> t++; BoatKind.HipMean -> m++; null -> {} }
    val n = (h + t + m).coerceAtLeast(1).toDouble()
    return RefShares(h / n, t / n, m / n)
}

/** Aantal halen per gekozen bootreferentie: (romp, voetenbord, heupgemiddelde) betrouwbaar, en het aantal onzekere halen. */
class StrokeSources(val hull: Int, val tap: Int, val hipMean: Int, val unsure: Int)

fun AnalysisResult.strokeSources(): StrokeSources {
    val q = assessed?.profiles?.mapNotNull { it.quality } ?: return StrokeSources(0, 0, 0, strokeList.size)
    fun n(k: BoatKind) = q.count { it.reliable && it.source == k }
    return StrokeSources(n(BoatKind.Hull), n(BoatKind.Tap), n(BoatKind.HipMean), q.count { !it.reliable } + (strokeList.size - q.size))
}

/** Aandeel beelden waarin de pixelstap een betrouwbare meting gaf (ok-vlag): romp en getikt punt. */
fun AnalysisResult.measuredShare(): Pair<Double, Double> {
    val n = raw.frames.size.coerceAtLeast(1).toDouble()
    return raw.frames.count { it.boat?.ok == true } / n to raw.frames.count { it.tap?.ok == true } / n
}

/** Analyse-info als platte tekst (voor het info-blok en "Kopiëren"); labels uit strings.xml. */
object AnalysisInfo {
    fun isDebuggable(context: Context): Boolean = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0

    fun text(context: Context, r: AnalysisResult): String {
        fun s(id: org.jetbrains.compose.resources.StringResource, vararg a: Any) = str(id, *a)
        fun f1(x: Double) = "%.1f".format(Locale.US, x)
        fun f0(x: Double) = "%.0f".format(Locale.US, x)
        val t = r.raw.timing
        val n = r.frames.size.coerceAtLeast(1)
        val total = r.raw.elapsedMs
        val strokes = r.strokeList
        val q = r.assessed?.profiles?.map { it.quality }
        val reliable = q?.count { it?.reliable == true } ?: 0
        val unsure = strokes.size - reliable
        val legs = r.legCounts()
        val out = ArrayList<String>()
        out.add(s(Res.string.info_h_app))
        out.add(s(Res.string.info_app, BuildConfig.VERSION_NAME, BuildConfig.BUILD_TIME))
        out.add(s(Res.string.info_device, Build.MANUFACTURER, Build.MODEL, Build.VERSION.RELEASE, Build.VERSION.SDK_INT))
        out.add(s(Res.string.info_h_video))
        out.add(s(Res.string.info_video, r.fileName, "${r.video.width}x${r.video.height}", f1(r.video.durationSec), r.video.rotation, r.video.mime, f1(r.video.frameRateHint)))
        out.add(s(Res.string.info_h_pipeline))
        out.add(s(Res.string.info_decoder, t.decoderName ?: "?", s(if (t.decoderHardware == true) Res.string.info_hardware else Res.string.info_software), if (t.softwareFallback) s(Res.string.info_fallback) else ""))
        out.add(s(Res.string.info_model, PoseRunner.MODEL_NAME, t.delegate))
        out.add(s(Res.string.info_frames, r.frames.size, r.raw.detectedFrames, f1(100.0 * r.raw.detectedFrames / n), r.raw.lostEpisodes, r.raw.refound, r.raw.stoppedAtSec?.let { f1(it) } ?: "-"))
        out.add(s(Res.string.info_time, f1(total / 1000.0), f1(total.toDouble() / n)))
        out.add(s(Res.string.info_time_split, f1(t.decodeMs.toDouble() / n), f1(t.cropMs.toDouble() / n), f1(t.poseMs.toDouble() / n), f1(t.redetectMs.toDouble() / n), f1(r.coreMs.toDouble() / n)))
        t.hull?.let { h ->
            fun ms(ns: Long, frames: Int) = if (frames > 0) f1(ns / 1e6 / frames) else "-"
            out.add(s(Res.string.info_hull_time, ms(h.hullNs, h.hullFrames), ms(h.hullCropNs, h.hullFrames), ms(h.pyramidNs, h.hullFrames), ms(h.trackNs, h.hullFrames), ms(h.seedNs, h.hullFrames), if (h.tapFrames > 0) ms(h.tapNs, h.tapFrames) else "-"))
        }
        out.add(s(Res.string.info_size, f0(t.torsoMedianPx), f0(t.torsoMinPx), f0(t.cropMedianPx), f0(t.cropMinPx)))
        out.add(s(Res.string.info_h_result))
        out.add(s(Res.string.info_result, strokes.size, f1(if (strokes.isEmpty()) 0.0 else strokes.map { it.spmRobust }.average()), r.params.strokes.method.id + "/" + r.mode.name.lowercase(), r.boatSource?.id ?: "-", s(if (r.params.strokes.eventDefinition == nl.roeicoach.core.EventDefinition.BLADE) Res.string.event_def_blade else Res.string.event_def_hand)))
        out.add(s(Res.string.info_reliable, reliable, unsure, strokes.count { it.tempoEstimated }))
        out.add(s(Res.string.info_legs, legs.model, legs.fallback))
        out.add(s(Res.string.info_h_boat))
        val sh = r.refShares()
        val ss = r.strokeSources()
        val (mh, mt) = r.measuredShare()
        out.add(s(Res.string.info_boat_sources, f0(100 * sh.hull), f0(100 * sh.tap), f0(100 * sh.hipMean)))
        out.add(s(Res.string.info_boat_strokes, ss.hull, ss.tap, ss.hipMean, ss.unsure))
        out.add(s(Res.string.info_boat_measured, f0(100 * mh), if (r.footTapPx != null) f0(100 * mt) + "%" else "-"))
        r.footTapPx?.let { out.add(s(Res.string.info_tap, f0(it.x), f0(it.y))) } ?: out.add(s(Res.string.info_tap_none))
        if (r.boatSource == BoatKind.HipMean) out.add(s(Res.string.info_boat_note))
        return out.joinToString("\n")
    }
}
