package nl.roeicoach.live

import nl.roeicoach.ui.str
import android.content.Context
import android.os.Build
import nl.roeicoach.BuildConfig
import java.util.Locale
import nl.roeicoach.shared.resources.Res
import nl.roeicoach.shared.resources.info_app
import nl.roeicoach.shared.resources.info_device
import nl.roeicoach.shared.resources.info_h_app
import nl.roeicoach.shared.resources.info_h_result
import nl.roeicoach.shared.resources.info_model
import nl.roeicoach.shared.resources.live_gps_weak
import nl.roeicoach.shared.resources.live_info_camera
import nl.roeicoach.shared.resources.live_info_copy
import nl.roeicoach.shared.resources.live_info_device
import nl.roeicoach.shared.resources.live_info_frames
import nl.roeicoach.shared.resources.live_info_gps
import nl.roeicoach.shared.resources.live_info_h_camera
import nl.roeicoach.shared.resources.live_info_h_pipeline
import nl.roeicoach.shared.resources.live_info_off
import nl.roeicoach.shared.resources.live_info_on
import nl.roeicoach.shared.resources.live_info_rec
import nl.roeicoach.shared.resources.live_info_resets
import nl.roeicoach.shared.resources.live_info_result
import nl.roeicoach.shared.resources.live_info_size
import nl.roeicoach.shared.resources.live_info_snap
import nl.roeicoach.shared.resources.live_info_split1
import nl.roeicoach.shared.resources.live_info_split2
import nl.roeicoach.shared.resources.live_info_steps
import nl.roeicoach.shared.resources.live_level_hard
import nl.roeicoach.shared.resources.live_level_ok
import nl.roeicoach.shared.resources.live_level_soft

/** Analyse-info voor de live-stand, in dezelfde stijl als die van de galerij (platte tekst, kopieerbaar) en met dezelfde labels waar mogelijk. */
object LiveInfo {
    fun text(context: Context, vm: LiveViewModel): String {
        fun s(id: org.jetbrains.compose.resources.StringResource, vararg a: Any) = str(id, *a)
        fun f1(x: Double) = "%.1f".format(Locale.US, x)
        fun f0(x: Double) = "%.0f".format(Locale.US, x)
        val e = vm.engine
        val st = e.stats
        val v = vm.view
        val out = ArrayList<String>()
        out.add(s(Res.string.info_h_app))
        out.add(s(Res.string.info_app, BuildConfig.VERSION_NAME, BuildConfig.BUILD_TIME))
        out.add(s(Res.string.info_device, Build.MANUFACTURER, Build.MODEL, Build.VERSION.RELEASE, Build.VERSION.SDK_INT))
        out.add(s(Res.string.live_info_h_camera))
        val caps = vm.caps
        val on = s(Res.string.live_info_on); val off = s(Res.string.live_info_off)
        out.add(
            s(
                Res.string.live_info_camera, caps?.lenses?.firstOrNull { it.id == (vm.lensId ?: "") }?.label ?: caps?.lenses?.firstOrNull()?.label ?: "-", f1(vm.zoom.toDouble()),
                e.videoInfo?.let { "${it.width}x${it.height} (rotatie ${it.rotation})" } ?: "-", caps?.recordQuality ?: "-",
                if (caps == null) "-" else if (vm.stabilization && (caps.videoStabilization || caps.previewStabilization)) on else off,
            ),
        )
        out.add(s(Res.string.live_info_h_pipeline))
        out.add(s(Res.string.info_model, nl.roeicoach.analysis.PoseModel.forUse(nl.roeicoach.analysis.PoseUse.Live).modelName, e.delegateUsed))
        out.add(s(Res.string.live_info_frames, st.framesIn, st.framesDone, st.framesDropped, f0(e.governor.fps), st.fpsSwitches, f1(e.governor.avgMs)))
        out.add(s(Res.string.live_info_steps, f1(st.cropMs), f1(st.poseMs), f1(st.poseThreadMs)))
        out.add(s(Res.string.live_info_snap, f1(st.fastMs), f0(st.latencyMs)))
        out.add(s(Res.string.live_info_split1, f1(st.queue.avg), f1(st.copy.avg), f1(st.cropYuv.avg), f1(st.cropBitmap.avg), f1(st.mpImage.avg), f1(st.detect.avg), f1(st.convert.avg), f1(st.rest.avg), f1(st.redetect.avg)))
        out.add(s(Res.string.live_info_split2, st.generalPathFrames, st.poseThread.n, st.lostFrames, f0(st.roiSrcPx.avg), f1(st.poseThread.avg)))
        out.add(s(Res.string.live_info_copy, f1(st.copyMs), vm.displayRotationText, e.videoInfo?.rotation ?: 0))
        out.add(s(Res.string.live_info_resets, e.resets, e.lastResetReason))
        out.add(s(Res.string.live_info_size, f0(e.sizeMedianPx), f0(LiveParams.SIZE_SOFT_PX), f0(LiveParams.SIZE_HARD_PX), s(when (v?.sizeLevel ?: SizeLevel.Ok) { SizeLevel.Ok -> Res.string.live_level_ok; SizeLevel.Soft -> Res.string.live_level_soft; SizeLevel.Hard -> Res.string.live_level_hard })))
        out.add(s(Res.string.info_h_result))
        out.add(s(Res.string.live_info_result, v?.strokeCount ?: 0, v?.spm?.let { f1(it) } ?: "-", nl.roeicoach.core.LiveRatio.format(v?.ratio)))
        vm.device.last()?.let { d ->
            out.add(s(Res.string.live_info_device, d.batteryPct, vm.device.consumedMah()?.let { f1(it) } ?: "-", d.currentMa?.let { f0(it) } ?: "-", DeviceMonitor.thermalName(d.thermalStatus), d.thermalHeadroom?.let { "%.2f".format(Locale.US, it) } ?: "-", f0(d.tSec / 60)))
        }
        val g = vm.gps
        out.add(s(Res.string.live_info_gps, if (vm.gpsDenied) "geweigerd" else if (g.hasFix) "fix" else "geen fix", g.speedMps?.let { "%.2f".format(Locale.US, it) } ?: "-", if (g.weak) s(Res.string.live_gps_weak) else "ok"))
        val r = vm.rec
        out.add(s(Res.string.live_info_rec, when (r) { is RecState.Recording -> "bezig"; is RecState.Saved -> "bewaard"; is RecState.Failed -> "mislukt"; RecState.Saving -> "bewaren"; RecState.Starting -> "starten"; RecState.Idle -> "-" }, (r as? RecState.Saved)?.frames ?: 0, (r as? RecState.Saved)?.let { if (it.durationSec > 0) f1(it.frames / it.durationSec) else "-" } ?: "-"))
        return out.joinToString("\n")
    }
}
