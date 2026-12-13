package nl.roeicoach.shared

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import nl.roeicoach.data.FileSessionStore
import nl.roeicoach.data.SessionStore
import nl.roeicoach.data.openAppDatabase
import nl.roeicoach.data.sessionsRoot
import nl.roeicoach.demo.DemoData
import nl.roeicoach.demo.ScreenshotData
import nl.roeicoach.erg.ErgBlock
import nl.roeicoach.erg.ErgChoice
import nl.roeicoach.erg.ErgLiveHooks
import nl.roeicoach.erg.IosBluetoothAccess
import nl.roeicoach.erg.IosErgHost
import nl.roeicoach.erg.ErgViewModel
import nl.roeicoach.gallery.GalleryState
import nl.roeicoach.gallery.IosVideoStore
import nl.roeicoach.gallery.GalleryViewModel
import nl.roeicoach.gallery.copyPickedVideo
import nl.roeicoach.ui.elapsedMs
import nl.roeicoach.video.ScrubController
import nl.roeicoach.gallery.iosVideoSurface
import nl.roeicoach.gallery.showIosVideoPicker
import nl.roeicoach.sessions.SessionsViewModel
import nl.roeicoach.live.DebugVideoCameraSource
import nl.roeicoach.live.IosLiveHost
import nl.roeicoach.live.IosLivePlatform
import nl.roeicoach.live.IosLiveRuntime
import nl.roeicoach.live.LiveScreen
import nl.roeicoach.live.LiveViewModel
import nl.roeicoach.live.runLiveDemo
import nl.roeicoach.data.appSupportDir
import okio.Path.Companion.toPath
import nl.roeicoach.ui.AppNav
import nl.roeicoach.ui.AppSettings
import nl.roeicoach.ui.IosPlatformContext
import nl.roeicoach.ui.IosPlatformActions
import nl.roeicoach.ui.LocalPlatformActions
import nl.roeicoach.ui.LocalVideoSurface
import nl.roeicoach.ui.NavSlots
import nl.roeicoach.ui.StartScreen
import nl.roeicoach.ui.fmt
import nl.roeicoach.ui.logError
import nl.roeicoach.ui.logInfo
import nl.roeicoach.ui.theme.RoeiCoachTheme
import kotlinx.coroutines.delay
import platform.Foundation.NSBundle
import platform.Foundation.NSURL
import platform.Foundation.NSUserDefaults
import platform.UIKit.UIApplication

/**
 * The iOS app (phase 9b-6): the same navigation chain as Android (`AppNav`): Home, Gallery (with player and crew screen), Sessions with the report, Ergometer, Settings and Help.
 * What has no iOS code yet (the drone mode and video export) is disabled or reports that it is not possible yet; see `IosHosts`.
 *
 * Only for the CI and getting acquainted: `-demo` clears the storage and puts fake sessions in it (stick figure, made in code; no real footage), `-screen <name>` opens that screen directly
 * (with `-demo`: `sessions`, `report`, `report-erg`, `gallery`, `player`, `crew`, `erg`).
 *
 * For the player on a real video (phase 9c-1), `-demovideo YES` links the fake analysis to `demo-video.mp4` from the app bundle (made by the CI with ffmpeg, not in git):
 * - `-screen player -demovideo YES`: the player with the skeleton over that video (without `-demo`: only the fake analysis, no fake sessions in the storage);
 * - `-screen pick -demovideo YES`: the flow after choosing a video (copy not needed): the player without analysis;
 * - `-demoseek <s>`: pauses and seeks exactly to that second; `-demoplay YES`: lets it play; `-demospeed <x>`: the speed.
 * The outcome is in the console (`DEMO_SEEK`, `DEMO_PLAY`).
 *
 * `-screen pdf -demo YES [-demovideo YES]` (phase 9c-3) writes the PDF reports of the fake sessions to `<Application Support>/pdf-demo/` (see `writeDemoPdfs`); the CI turns them into PNG images.
 */
@Composable
fun IosApp(startScreen: String?, version: String, demo: Boolean) {
    val settings = remember { AppSettings.get(IosPlatformContext).also { s -> NSUserDefaults.standardUserDefaults.let { d -> if (d.objectForKey("ergdemo") != null) s.updateShowDemoErgs(d.boolForKey("ergdemo")) } } } // CI only: `-ergdemo YES|NO` sets the setting "Demo-ergometers tonen"
    val store: SessionStore = remember { FileSessionStore(openAppDatabase(), sessionsRoot(), (appSupportDir().toString() + "/sidecars").toPath(), appVersion = version, onWarning = { m, t -> logError("RoeiCoach", m, t) }) }
    val gallery = remember { GalleryViewModel(store, IosGalleryHost(), settings) }
    val sessions = remember { SessionsViewModel(store, IosSessionsHost(settings), version) }
    val live = remember { LiveViewModel(IosLiveHost(settings, store, version), settings) }
    val erg = remember { ErgViewModel(IosErgHost(version, store)) }
    val name = startScreen?.lowercase()
    val start = remember { StartScreen.entries.firstOrNull { it.name.equals(name?.substringBefore('-'), ignoreCase = true) } ?: StartScreen.Home }
    var ready by remember { mutableStateOf(false) }
    val defaults = NSUserDefaults.standardUserDefaults
    // CI only: `-demovideoname <resource>` picks another video from the bundle (the rendered rower of the store screenshots: `demo-rower`, `demo-crew`)
    val demoVideo = remember { if (defaults.boolForKey("demovideo")) NSBundle.mainBundle.pathForResource(defaults.stringForKey("demovideoname") ?: "demo-video", "mp4") else null }
    // CI only (store screenshots): `-screenshotdata YES` seeds the synthetic rower sessions of `ScreenshotData` instead of the stick-figure sessions of `DemoData`; `-scrolly <px>` scrolls the report
    val screenshotData = remember { defaults.boolForKey("screenshotdata") }
    val debugScroll = remember { defaults.integerForKey("scrolly").toInt() }
    // CI only: `-screen live -livecamera debug` plays a test video as the camera (the simulator has none)
    val debugCamera = remember { if (name == "live" && defaults.stringForKey("livecamera") == "debug") DebugVideoCameraSource(live.engine, IosLiveRuntime, live) else null }
    val livePlatform = remember { IosLivePlatform(IosLiveRuntime, debugCamera) }
    LaunchedEffect(Unit) {
        var playUri = ""
        try {
            // remove copies of chosen videos without a session (those of saved sessions stay)
            val (removed, kept) = IosVideoStore.cleanup(store)
            logInfo("RoeiCoach", "VIDEO_CLEANUP removed=$removed kept=$kept")
            if (demoVideo != null && !demo && name == "player") {
                gallery.showResult(demoVideo, DemoData.analyse("Demo 20 spm", 20.0))
                gallery.galleryOpen = true
            } else if (demoVideo != null && name == "pick") {
                // the same copy step as the video picker (to Application Support/videos), then the normal flow after picking: find persons, choose rider
                val copied = copyPickedVideo(NSURL.fileURLWithPath(demoVideo)) ?: error("copying the demo video failed")
                gallery.galleryOpen = true
                gallery.onVideoPicked(copied)
                repeat(600) { if (!gallery.selectionReady()) delay(100) }
                logInfo("RoeiCoach", "PICK_SELECTED ${gallery.selectionSummary()}")
            } else if (name == "live") {
                // the live screen (phase 9c-4); with `-livecamera debug` the whole flow on a test video, see `runLiveDemo`
                ready = true
                if (debugCamera != null) runLiveDemo(live, sessions, debugCamera, defaults) { delay(defaults.stringForKey("liveholdms")?.toLongOrNull() ?: 8000L) } else live.liveOpen = true
            } else if (name == "analyse") {
                // the full flow on a test video from the bundle (phase 9c-2): pick, find rider, analyse with progress, the player, save as a session
                gallery.galleryOpen = true
                ready = true // show the screen right away: the screenshots are exactly of what is visible during the analysis
                runAnalyseDemo(gallery, store, defaults)
            } else if (demo) {
                val t0 = nl.roeicoach.ui.elapsedMs()
                val ids = if (screenshotData) ScreenshotData.seed(store, NSBundle.mainBundle.pathForResource("demo-rower", "mp4") ?: DemoData.VIDEO_URI, NSBundle.mainBundle.pathForResource("demo-crew", "mp4") ?: DemoData.VIDEO_URI) else DemoData.seed(store)
                logInfo("RoeiCoach", "DEMO_SEEDED ms=${nl.roeicoach.ui.elapsedMs() - t0}")
                if (name == "pdf") writeDemoPdfs(store, ids, demoVideo, version)
                when (name) {
                    "sessions" -> sessions.open = true
                    "report" -> { sessions.open = true; sessions.openSession(ids[0]) }
                    "report-erg" -> { sessions.open = true; sessions.openSession(ids[2]) }
                    "gallery" -> gallery.galleryOpen = true
                    "player" -> store.open(ids[0])?.let { o -> gallery.showResult(demoVideo ?: o.entity.videoUri, o.result); gallery.galleryOpen = true }
                    "crew" -> store.openCrew(ids[3])?.let { c -> gallery.showCrew(c.entity.videoUri, c.crew, ids[3], c.entity.boatType ?: ""); gallery.galleryOpen = true }
                    "erg" -> { erg.sessionMode = true; erg.choice = ErgChoice.DEMO_PM5; erg.connect(null); erg.autoCamera = defaults.boolForKey("ergcamera"); erg.screenOpen = true }
                }
            } else when (name) {
                "sessions" -> sessions.open = true
                "gallery" -> gallery.galleryOpen = true
                "erg" -> {
                    erg.sessionMode = true; erg.screenOpen = true
                    // CI only: `-ergscan YES` starts a scan for a PM5 (the simulator has no Bluetooth: the screen must say so)
                    if (defaults.boolForKey("ergscan")) { erg.choice = ErgChoice.PM5; erg.scan() }
                }
            }
            if (demoVideo != null && name == "player") driveDemoPlayer(gallery, playUri.ifEmpty { demoVideo }, defaults)
        } catch (t: Throwable) {
            logError("RoeiCoach", "starting screen '$name' failed", t)
        }
        ready = true
        logInfo("RoeiCoach", "DEMO_READY screen=$name")
        // only for the CI: show the video picker (the CI puts a video in the simulator's library with `simctl addmedia`)
        if (defaults.boolForKey("demopicker")) {
            gallery.galleryOpen = true
            delay(1500)
            showIosVideoPicker { gallery.onVideoPicked(it) }
        }
    }
    CompositionLocalProvider(LocalVideoSurface provides iosVideoSurface, LocalPlatformActions provides IosPlatformActions, nl.roeicoach.ui.LocalDebugInitialScroll provides debugScroll) { RoeiCoachTheme {
        if (!ready) androidx.compose.material3.Text("Nepdata laden…", modifier = androidx.compose.ui.Modifier.padding(64.dp))
        else AppNav(
            version = version, settings = settings, gallery = gallery, sessions = sessions, erg = erg,
            bluetooth = { onResult -> remember { IosBluetoothAccess() }.onResult(onResult) },
            slots = NavSlots(
                liveOpen = live.liveOpen,
                live = { onAnalyse -> LiveScreen(live, livePlatform, onBack = { live.exit(); live.liveOpen = false }, onAnalyse = { id -> live.exit(); live.liveOpen = false; onAnalyse(id) }) },
                onLive = { live.liveOpen = true },
                ergCamera = { onBack, onAnalysis ->
                    LiveScreen(
                        live, livePlatform, onBack = { live.exit(); onBack() },
                        erg = ErgLiveHooks(erg, settings, IosBluetoothAccess().message(ErgBlock.NO_PERMISSION), onAnalysis = { id -> live.exit(); onAnalysis(id) }).asLiveMode(),
                    )
                },
                onOpenUrl = { url, _ -> NSURL.URLWithString(url)?.let { UIApplication.sharedApplication.openURL(it, options = emptyMap<Any?, Any?>(), completionHandler = null) } }),
            startScreen = start,
        )
    } }
}

/** Only for the CI: speed, seeking and playing on the demo video player (see `IosApp`); writes the outcome to the console. */
private suspend fun driveDemoPlayer(gallery: GalleryViewModel, uri: String, defaults: NSUserDefaults) {
    val p = gallery.playerFor(uri, 20.0)
    defaults.stringForKey("demospeed")?.toFloatOrNull()?.let { p.setSpeed(it) }
    defaults.stringForKey("demoseek")?.toDoubleOrNull()?.let { sec ->
        p.pause()
        p.seekToMs((sec * 1000).toLong())
        delay(2500)
        logInfo("RoeiCoach", "DEMO_SEEK want_ms=${(sec * 1000).toLong()} pos_ms=${p.positionMs} playing=${p.isPlaying} speed=${p.speed}")
    }
    if (defaults.boolForKey("demoscrub")) {
        // fast drags (one every 8 ms for 2 s, 1 s to 11 s) followed by a release at 7.3 s: throttled inexact seeks, then exactly one exact seek
        var inexact = 0
        var exactSeeks = 0
        val ctl = ScrubController({ ms, exact, done -> if (exact) exactSeeks++ else inexact++; p.seekToMs(ms, exact, done) }, ::elapsedMs)
        p.pause()
        val t0 = nl.roeicoach.ui.elapsedMs()
        ctl.begin(1000)
        for (i in 1..250) { ctl.drag(1000L + i * 40L); ctl.pump(); delay(8) }
        val dragMs = nl.roeicoach.ui.elapsedMs() - t0
        ctl.end(7300)
        delay(2500)
        logInfo("RoeiCoach", "DEMO_SCRUB drags=250 drag_ms=$dragMs inexact=$inexact exact=$exactSeeks pos_ms=${p.positionMs} target=${ctl.targetMs} active=${ctl.active}")
    }
    if (defaults.boolForKey("demoplay")) {
        val from = p.positionMs
        p.play()
        delay(3000)
        logInfo("RoeiCoach", "DEMO_PLAY from_ms=$from to_ms=${p.positionMs} playing=${p.isPlaying} speed=${p.speed}")
    }
}

private fun GalleryViewModel.selectionReady(): Boolean {
    val s = state.value
    return s is GalleryState.Selecting && !s.autoBusy
}

private fun GalleryViewModel.selectionSummary(): String {
    val s = state.value as? GalleryState.Selecting ?: return "state=${state.value::class.simpleName}"
    return "video=${s.video.width}x${s.video.height} rot=${s.video.rotation} dur=${s.video.durationSec} roi=${s.roi?.let { "${it.x},${it.y},${it.w},${it.h}" }} needsTap=${s.needsTap}"
}

/**
 * CI only (`-screen analyse -analysevideo <name>`): the full 9c-2 flow on a test video from the bundle, with messages in the console:
 * `PICK_SELECTED` (the chosen rider), `ANALYSE_PROGRESS`/`ANALYSE_MEM` (progress and memory), `ANALYSE_DONE`, `ANALYSE_POSE` (landmarks for the comparison) and `SESSION_SAVED`.
 * With `-analysestop YES` it does not wait for the end (for the screenshot in the middle of the analysis); `-demoseek <s>` then seeks in the player.
 */
private suspend fun runAnalyseDemo(gallery: GalleryViewModel, store: SessionStore, defaults: NSUserDefaults) {
    val name = defaults.stringForKey("analysevideo") ?: "analyse-test"
    val path = NSBundle.mainBundle.pathForResource(name, "mp4") ?: error("$name.mp4 is missing from the bundle")
    val copied = copyPickedVideo(NSURL.fileURLWithPath(path)) ?: error("copying the test video failed")
    val t0 = nl.roeicoach.ui.elapsedMs()
    gallery.onVideoPicked(copied)
    repeat(1200) { if (!gallery.selectionReady()) delay(100) }
    logInfo("RoeiCoach", "PICK_SELECTED ${gallery.selectionSummary()} ms=${nl.roeicoach.ui.elapsedMs() - t0}")
    val sel = gallery.state.value as? GalleryState.Selecting ?: error("no selection reached: ${gallery.state.value::class.simpleName}")
    if (sel.roi == null) gallery.onTap(0.5, 0.5) // the app did not dare to choose: tap in the middle of the image (the test video has one person)
    val t1 = nl.roeicoach.ui.elapsedMs()
    gallery.startAnalysis()
    var lastLogged = -1
    var lastMem = -1
    while (true) {
        val st = gallery.state.value
        if (st is GalleryState.Analysing) {
            if (st.done / 10 != lastLogged / 10 || lastLogged < 0) { lastLogged = st.done; logInfo("RoeiCoach", "ANALYSE_PROGRESS done=${st.done} total=${st.total} ms=${nl.roeicoach.ui.elapsedMs() - t1}") }
            if (st.done / 30 != lastMem / 30) { lastMem = st.done; logInfo("RoeiCoach", "ANALYSE_MEM done=${st.done} peakMb=${peakMemoryMb()}") }
        }
        if (st is GalleryState.Done || st is GalleryState.Failed) break
        if (defaults.boolForKey("analysestop") && st is GalleryState.Analysing && st.done >= 25) {
            delay(60_000) // the CI now takes the screenshot and stops the app
        }
        delay(200)
    }
    val st = gallery.state.value
    if (st is GalleryState.Failed) { logInfo("RoeiCoach", "ANALYSE_FAILED ${st.detail}"); return }
    val result = (st as GalleryState.Done).result
    val raw = result.raw
    logInfo("RoeiCoach", "ANALYSE_DONE frames=${result.frames.size} detected=${raw.detectedFrames} strokes=${result.strokeList.size} lost=${raw.lostEpisodes} stopped=${raw.stoppedAtSec} ms=${nl.roeicoach.ui.elapsedMs() - t1} peakMb=${peakMemoryMb()}")
    // landmarks of a few frames, for the comparison between test videos (normalised in the displayed image)
    for (f in listOf(10, 30, 50)) {
        val p = raw.frames.getOrNull(f)?.persons?.firstOrNull() ?: continue
        logInfo("RoeiCoach", "ANALYSE_POSE frame=$f " + (0 until 33).joinToString(" ") { "${fmt(p[it].x, 4)},${fmt(p[it].y, 4)}" })
    }
    repeat(300) { if (gallery.savedSessionId == null) delay(100) }
    logInfo("RoeiCoach", "SESSION_SAVED id=${gallery.savedSessionId} sessions=${store.list().size}")
    defaults.stringForKey("demoseek")?.toDoubleOrNull()?.let { sec ->
        val p = gallery.playerFor(copied, raw.video.durationSec)
        p.pause()
        p.seekToMs((sec * 1000).toLong())
        delay(2500)
        logInfo("RoeiCoach", "DEMO_SEEK want_ms=${(sec * 1000).toLong()} pos_ms=${p.positionMs}")
    }
}
