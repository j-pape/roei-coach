package nl.roeicoach.live

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nl.roeicoach.analysis.VideoAnalyzer
import nl.roeicoach.core.Pt
import nl.roeicoach.core.Roi
import nl.roeicoach.video.VideoDecoder
import nl.roeicoach.video.YuvCrop
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Alleen in debuggable builds: speelt een videobestand frame voor frame als camerabron af, langs precies dezelfde weg als de camera (YUV-beelden
 * in de [LiveEngine]: dezelfde pijplijn, draden en momentopnamen). Om de live-uitkomst te vergelijken met de galerij (zelfde video) en de tijd per stap
 * te meten zonder camera.
 *
 *   adb shell am start -n nl.roeicoach/.MainActivity --es debug_live_replay /sdcard/Android/data/nl.roeicoach/files/J06.mp4 \
 *       --es debug_roi 0.555,0.31,0.15,0.2 [--es debug_live_mode parity|realtime] [--es debug_live_name J06]
 *
 * `parity` (standaard): geen beelden laten vallen (wacht tot de analyse klaar is met het vorige), zo snel als de analyse kan: voor de vergelijking met de galerij.
 * `realtime`: beelden op de echte kloktijd aanbieden, met alleen-het-laatste-beeld (zoals de camera): meet de doorvoer en de terugval naar 15 fps.
 * Schrijft `export/<naam>-live.json` met de halen, het SPM-verloop en de tijden per stap.
 */
object LiveReplay {
    fun handle(context: Context, intent: Intent, vm: LiveViewModel): Boolean {
        if (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0) return false
        val path = intent.getStringExtra("debug_live_replay") ?: return false
        val roi = intent.getStringExtra("debug_roi")?.split(",")?.map { it.trim().toDouble() }?.takeIf { it.size == 4 } ?: listOf(0.4, 0.4, 0.15, 0.2)
        // debug_live_rotation=90: de beelden worden als zijwaarts (rotatie 90) aangeboden, zoals bij een camera waarvan de targetRotation niet bij de schermstand past;
        // debug_roi blijft in het upright beeld, het middelpunt wordt hier naar het getoonde (gedraaide) beeld omgerekend
        forcedRotation = intent.getStringExtra("debug_live_rotation")?.toIntOrNull()
        val cx = roi[0] + roi[2] / 2; val cy = roi[1] + roi[3] / 2
        val center = when (forcedRotation) { 90 -> Pt(1 - cy, cx); 180 -> Pt(1 - cx, 1 - cy); 270 -> Pt(cy, 1 - cx); else -> Pt(cx, cy) }
        val realtime = intent.getStringExtra("debug_live_mode") == "realtime"
        val name = intent.getStringExtra("debug_live_name") ?: File(path).nameWithoutExtension
        val hold = intent.getStringExtra("debug_live_hold")?.toLongOrNull() ?: 0L
        sidecarTest = intent.getStringExtra("debug_live_sidecar") == "1"
        vm.engine.debugNoLegSeed = intent.getStringExtra("debug_live_noleg") == "1"
        vm.replay = true
        vm.rowerTap = center
        vm.liveOpen = true
        vm.enter()
        vm.viewModelScope.launch(Dispatchers.Default) { run(context.applicationContext, vm, path, center, realtime, name, hold) }
        return true
    }

    private suspend fun run(ctx: Context, vm: LiveViewModel, path: String, center: Pt, realtime: Boolean, name: String, holdMs: Long) {
        val engine = vm.engine
        val decoder = VideoDecoder(ctx, Uri.fromFile(File(path)))
        val info = decoder.probe()
        engine.selectRower(center.x, center.y)
        // test van het zijspoor: schrijf alle beelden als bij een opname en lees ze terug
        val sideFile = File(ctx.getExternalFilesDir(null), "sidecars/replay-$name.roei.json")
        val writer = if (sidecarTest) SidecarWriter(sideFile) else null
        if (writer != null) {
            writer.begin(SidecarWriter.Header("Roei-coach", "replay", "-", "emulator", "-", "$name.mp4", info.width, info.height, info.rotation, 30.0, center, 0.0, "CPU"))
            engine.frameSink = { raw -> writer.addFrame(raw) }
        }
        val t0Wall = SystemClock.elapsedRealtime()
        var offered = 0
        var skipped = 0
        var bg: Bitmap? = null
        decoder.decodeRaster(VideoAnalyzer.FPS, 0.0) { i, pts, frame ->
            if (realtime) {
                // op de kloktijd van de video aanbieden; loopt de analyse achter, dan wordt het beeld vervangen of valt het weg (zoals bij de camera)
                val wait = pts * 1000 - (SystemClock.elapsedRealtime() - t0Wall)
                if (wait > 0) delay(wait.toLong())
                val gate = 0.92 / engine.targetFps
                if (offered > 0 && pts - lastPts < gate) { return@decodeRaster }
            }
            var pf = engine.pool.obtain()
            if (pf == null && !realtime) { while (pf == null) { delay(2); pf = engine.pool.obtain() } }
            if (pf == null) { skipped++; return@decodeRaster }
            pf.fillFrom(frame, forcedRotation ?: info.rotation)
            pf.timeSec = pts
            lastPts = pts
            offered++
            if (realtime) engine.offer(pf) else engine.offerBlocking(pf)
            if (i % 3 == 0) {
                val rotSwap = (forcedRotation ?: info.rotation) % 180 != 0
                val w = 960; val h = if (rotSwap) (960.0 * info.width / info.height).toInt() else (960.0 * info.height / info.width).toInt()
                val b = bg?.takeIf { it.width == w && it.height == h } ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val px = IntArray(w * h)
                YuvCrop.cropToArgb(frame, Roi(0.0, 0.0, 1.0, 1.0), forcedRotation ?: info.rotation, w, h, px)
                b.setPixels(px, 0, w, 0, 0, w, h)
                bg = Bitmap.createBitmap(b)
                vm.replayFrame = bg
            }
        }
        // laatste beelden en momentopnamen laten uitlopen
        delay(4000)
        val ms = SystemClock.elapsedRealtime() - t0Wall
        write(ctx, vm, name, realtime, offered, skipped, ms)
        if (writer != null) {
            engine.frameSink = null
            val strokes = synchronized(engine.sessionStrokes) { engine.sessionStrokes.toList() }
            writer.finish(SidecarWriter.Footer(strokes, listOf(GpsPoint(1.0, 52.0, 5.0, 4.0, 5.0), GpsPoint(2.0, 52.0, 5.00006, 4.0, 5.0)), engine.bootSourceLabel, engine.footMode, engine.footSeedPx, engine.footReseeds, ms / 1000.0, "-", emptyMap(), emptyList()))
            val back = SidecarReader.read(sideFile)
            val nonEmpty = back.frames.count { it.persons.isNotEmpty() }
            android.util.Log.i("RoeiCoach", "SIDECAR_TEST written=${writer.frameCount} read=${back.frames.size} withPerson=$nonEmpty strokes=${back.strokes.size} gps=${back.gps.size} bytes=${sideFile.length()} foot=${back.footMode} wh=${back.width}x${back.height}")
        }
        android.util.Log.i("RoeiCoach", "LIVE_REPLAY_DONE name=$name mode=${if (realtime) "realtime" else "parity"} offered=$offered strokes=${engine.sessionStrokes.size} ms=$ms")
        if (holdMs > 0) delay(holdMs)
    }

    @Volatile private var lastPts = 0.0
    @Volatile private var sidecarTest = false
    @Volatile private var forcedRotation: Int? = null

    private fun write(ctx: Context, vm: LiveViewModel, name: String, realtime: Boolean, offered: Int, skipped: Int, wallMs: Long) {
        val e = vm.engine
        val st = e.stats
        val o = JSONObject()
        o.put("format", "roei-coach-live-replay-1").put("name", name).put("mode", if (realtime) "realtime" else "parity")
        o.put("offered", offered).put("skippedNoBuffer", skipped).put("wallMs", wallMs)
        o.put("framesIn", st.framesIn).put("framesDone", st.framesDone).put("framesDropped", st.framesDropped).put("hullSkipped", e.hullSkippedFrames)
        o.put("analysisFps", e.governor.fps).put("fpsSwitches", st.fpsSwitches).put("avgMsPerFrame", e.governor.avgMs)
        o.put(
            "stepMs",
            JSONObject().put("crop", st.cropMs).put("pose", st.poseMs).put("poseThread", st.poseThreadMs).put("hull", st.hullMs).put("tap", st.tapMs).put("hullThread", st.hullThreadMs)
                .put("fastSnapshot", st.fastMs).put("fullSnapshot", st.fullMs).put("fullCount", st.fullCount).put("latency", st.latencyMs),
        )
        // controle: het auto-voetenbord moet na ~2-3 halen gezaaid zijn (hooguit 4 halen bekend op dat moment)
        val seeded = e.firstSeedAtSec != null
        val seedOk = seeded && e.firstSeedAtStrokes <= 4
        o.put("seedCheck", JSONObject().put("pass", seedOk).put("seeded", seeded).put("atSec", e.firstSeedAtSec ?: JSONObject.NULL).put("atStrokes", e.firstSeedAtStrokes).put("status", e.seedStatus))
        android.util.Log.i("RoeiCoach", "LIVE_REPLAY_CHECK name=$name seedPass=$seedOk seeded=$seeded atSec=${e.firstSeedAtSec} atStrokes=${e.firstSeedAtStrokes} status=${e.seedStatus}")
        o.put("footMode", e.footMode).put("footReseeds", e.footReseeds).put("bootSource", e.bootSourceLabel ?: JSONObject.NULL)
        val strokes = JSONArray()
        synchronized(e.sessionStrokes) {
            for (s in e.sessionStrokes) strokes.put(JSONObject().put("catch", s.catchTimeSec).put("finish", s.finishTimeSec).put("next", s.nextCatchTimeSec).put("spm", s.spm).put("spmRobust", s.spmRobust).put("rollingSpmRobust", s.rollingSpmRobust))
        }
        o.put("strokes", strokes)
        val tr = JSONArray()
        synchronized(e.spmTrace) { for ((t, v) in e.spmTrace) tr.put(JSONArray(listOf(t, v))) }
        o.put("spmTrace", tr)
        o.put("analysisInfo", LiveInfo.text(ctx, vm))
        val f = File(ctx.getExternalFilesDir(null), "export/$name-live.json")
        f.parentFile?.mkdirs()
        f.writeText(o.toString())
    }
}
