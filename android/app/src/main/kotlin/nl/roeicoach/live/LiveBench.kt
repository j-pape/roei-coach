package nl.roeicoach.live

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.SystemClock
import kotlinx.coroutines.delay
import nl.roeicoach.BuildConfig
import nl.roeicoach.core.Roi
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Instelling van de benchmark (zie [LiveBench]). */
class BenchConfig(val roi: Roi, val frames: Int, val record: Boolean)

/**
 * Alleen in debuggable builds: benchmark van de live-pijplijn met de echte camera (Preview + ImageAnalysis + optioneel VideoCapture), zonder dat er een
 * roeier in beeld hoeft te zijn. Elk beeld wordt op een vast kader uitgesneden (crop, bitmap, MPImage, model; pose mag niets vinden) en de romp-stap draait op
 * hetzelfde kader. Na `debug_live_bench_frames` verwerkte beelden (standaard 300) gaan de tijden per substap naar
 * `Android/data/nl.roeicoach/files/export/bench-<tijd>.json` en logcat (tag `RoeiBench`), waarna de app zichzelf afsluit en de camera loslaat.
 *
 *   adb shell pm grant nl.roeicoach android.permission.CAMERA
 *   adb shell am start -n nl.roeicoach/.MainActivity --es debug_live_bench 1 [--es debug_roi 0.45,0.35,0.15,0.25] [--es debug_live_bench_frames 300] [--es debug_live_bench_record 1]
 *   adb logcat -s RoeiBench            (voortgang en samenvatting)
 *   adb pull /sdcard/Android/data/nl.roeicoach/files/export/ ...   (bench-<tijd>.json)
 *
 * `debug_live_bench_record 1` neemt tijdens de benchmark ook op (naar Movies/Roei-coach; het extra encoder-werk hoort bij een realistische last).
 */
object LiveBench {
    const val TAG = "RoeiBench"

    fun handle(context: Context, intent: Intent, vm: LiveViewModel): Boolean {
        if (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0) return false
        if (intent.getStringExtra("debug_live_bench") != "1") return false
        val r = intent.getStringExtra("debug_roi")?.split(",")?.map { it.trim().toDouble() }?.takeIf { it.size == 4 } ?: listOf(0.45, 0.35, 0.15, 0.25)
        val frames = intent.getStringExtra("debug_live_bench_frames")?.toIntOrNull() ?: 300
        vm.bench = BenchConfig(Roi(r[0], r[1], r[2], r[3]), frames, intent.getStringExtra("debug_live_bench_record") == "1")
        vm.liveOpen = true
        android.util.Log.i(TAG, "bench aangevraagd: roi=$r frames=$frames record=${vm.bench!!.record}")
        return true
    }

    suspend fun run(vm: LiveViewModel, camera: LiveCamera, activity: Activity?) {
        val cfg = vm.bench ?: return
        val e = vm.engine
        val st = e.stats
        val t0 = SystemClock.elapsedRealtime()
        vm.enter()
        e.startBench(cfg.roi)
        android.util.Log.i(TAG, "bench gestart (camera ${vm.caps?.recordQuality}, analysebeeld ${camera.analysisSize}, schermdraaiing ${camera.displayRotation * 90})")
        if (cfg.record) vm.startRecording(camera)
        var err: String? = null
        val deadline = t0 + 30_000L + cfg.frames * 200L
        var lastLog = t0
        while (st.framesDone < cfg.frames) {
            delay(250)
            val now = SystemClock.elapsedRealtime()
            if (now - t0 > 20_000 && st.framesIn == 0L) { err = "geen camerabeelden na 20 s (cameratoestemming? andere app gebruikt de camera?)"; break }
            if (now > deadline) { err = "time-out: ${st.framesDone} van ${cfg.frames} beelden"; break }
            if (now - lastLog > 3000) { lastLog = now; android.util.Log.i(TAG, "voortgang ${st.framesDone}/${cfg.frames} beelden") }
        }
        val elapsed = SystemClock.elapsedRealtime() - t0
        val sample = vm.device.sample()
        if (cfg.record) { vm.stopRecording(camera); delay(3000) }
        val o = JSONObject()
        o.put("format", "roei-coach-live-bench-1").put("time", SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date()))
        o.put("app", "${BuildConfig.VERSION_NAME} (${BuildConfig.BUILD_TIME})").put("device", "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        o.put("config", JSONObject().put("roi", "${cfg.roi.x},${cfg.roi.y},${cfg.roi.w},${cfg.roi.h}").put("frames", cfg.frames).put("record", cfg.record))
        val caps = vm.caps
        o.put(
            "camera",
            JSONObject().put("analysisSize", camera.analysisSize?.toString() ?: "-").put("recordQuality", caps?.recordQuality ?: "-").put("displayRotationDeg", camera.displayRotation * 90)
                .put("imageRotationDeg", camera.lastRotation).put("lenses", caps?.lenses?.joinToString { it.label } ?: "-").put("stabilization", vm.stabilization),
        )
        o.put("error", err ?: JSONObject.NULL)
        val sec = elapsed / 1000.0
        o.put(
            "run",
            JSONObject().put("elapsedMs", elapsed).put("framesIn", st.framesIn).put("framesDone", st.framesDone).put("framesDropped", st.framesDropped)
                .put("analysisFpsMeasured", st.framesDone / sec).put("cameraFramesOfferedPerSec", st.framesIn / sec).put("governorFps", e.governor.fps).put("fpsSwitches", st.fpsSwitches)
                .put("hullSkipped", e.hullSkippedFrames).put("generalPathFrames", st.generalPathFrames).put("poseFoundFrames", maxOf(0L, st.framesDone - st.lostFrames)),
        )
        fun stage(a: Acc) = JSONObject().put("avgMs", a.avg).put("p50Ms", a.pct(0.5)).put("p95Ms", a.pct(0.95)).put("n", a.n)
        o.put(
            "stages",
            JSONObject().put("cameraCopy", stage(st.copy)).put("waitForPoseThread", stage(st.queue)).put("cropYuvToArgb", stage(st.cropYuv)).put("bitmap", stage(st.cropBitmap))
                .put("mpImage", stage(st.mpImage)).put("model", stage(st.detect)).put("resultConvert", stage(st.convert)).put("poseThreadOther", stage(st.rest))
                .put("waitForHullThread", stage(st.hullPut)).put("poseThreadTotal", stage(st.poseThread)).put("hullThreadTotal", stage(st.hullThread))
                .put("hullStepEma", st.hullMs).put("tapStepEma", st.tapMs).put("roiSourceLongSidePx", st.roiSrcPx.avg).put("cameraToScreenLatencyEmaMs", st.latencyMs),
        )
        o.put("device_sample", JSONObject().put("batteryPct", sample.batteryPct).put("currentMa", sample.currentMa ?: JSONObject.NULL).put("thermalStatus", DeviceMonitor.thermalName(sample.thermalStatus)).put("thermalHeadroom", sample.thermalHeadroom ?: JSONObject.NULL))
        o.put("analysisInfo", LiveInfo.text(vm.getApplication(), vm))
        val ctx = vm.getApplication<android.app.Application>()
        val file = File(ctx.getExternalFilesDir(null), "export/bench-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()) + ".json")
        file.parentFile?.mkdirs()
        file.writeText(o.toString(1))
        android.util.Log.i(TAG, "bench klaar: ${file.absolutePath} err=$err beelden=${st.framesDone} in ${"%.1f".format(Locale.US, sec)} s = ${"%.1f".format(Locale.US, st.framesDone / sec)} fps")
        for ((k, a) in listOf("kopie" to st.copy, "wacht-pose" to st.queue, "crop" to st.cropYuv, "bitmap" to st.cropBitmap, "mpimage" to st.mpImage, "model" to st.detect, "resultaat" to st.convert, "pose-draad-totaal" to st.poseThread, "romp-draad-totaal" to st.hullThread, "wacht-romp" to st.hullPut)) {
            android.util.Log.i(TAG, "%-18s gem %6.2f ms  p50 %6.2f  p95 %6.2f".format(Locale.US, k, a.avg, a.pct(0.5), a.pct(0.95)))
        }
        android.util.Log.i(TAG, "trage-crop-pad ${st.generalPathFrames}/${st.framesDone}; pose iets gevonden op ${st.framesDone - st.lostFrames}; herstarts ${e.resets}")
        vm.bench = null
        vm.exit()
        vm.liveOpen = false
        activity?.finishAndRemoveTask()
    }
}
