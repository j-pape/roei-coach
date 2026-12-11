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
import nl.roeicoach.erg.ErgChoice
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
import nl.roeicoach.ui.AppNav
import nl.roeicoach.ui.AppSettings
import nl.roeicoach.ui.IosPlatformContext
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
 * De iOS-app (fase 9b-6): dezelfde navigatieketen als Android (`AppNav`): Home, Galerij (met speler en ploegscherm), Sessies met het rapport, Ergometer, Instellingen en Help.
 * Wat nog geen iOS-code heeft (pdf en delen, camera, Bluetooth) staat uitgeschakeld of meldt dat het nog niet kan; zie `IosHosts`.
 *
 * Alleen voor de CI en kennismaking: `-demo` wist de opslag en zet er nepsessies in (stokfiguur, in code gemaakt; geen echte beelden), `-screen <naam>` opent dat scherm direct
 * (met `-demo`: `sessions`, `report`, `report-erg`, `gallery`, `player`, `crew`, `erg`).
 *
 * Voor de speler op een echte video (fase 9c-1) koppelt `-demovideo YES` de nepanalyse aan `demo-video.mp4` uit de app-bundle (door de CI met ffmpeg gemaakt, niet in git):
 * - `-screen player -demovideo YES`: de speler met het skelet over die video (zonder `-demo`: alleen de nepanalyse, geen nepsessies in de opslag);
 * - `-screen pick -demovideo YES`: de stroom na het kiezen van een video (kopie niet nodig): de speler zonder analyse;
 * - `-demoseek <s>`: pauzeert en zoekt exact naar die seconde; `-demoplay YES`: laat afspelen; `-demospeed <x>`: het tempo.
 * De uitkomst staat in de console (`DEMO_SEEK`, `DEMO_PLAY`).
 */
@Composable
fun IosApp(startScreen: String?, version: String, demo: Boolean) {
    val settings = remember { AppSettings.get(IosPlatformContext) }
    val store: SessionStore = remember { FileSessionStore(openAppDatabase(), sessionsRoot(), null, appVersion = version, onWarning = { m, t -> logError("RoeiCoach", m, t) }) }
    val gallery = remember { GalleryViewModel(store, IosGalleryHost(), settings) }
    val sessions = remember { SessionsViewModel(store, IosSessionsHost(), version) }
    val erg = remember { ErgViewModel(IosErgHost(version)) }
    val name = startScreen?.lowercase()
    val start = remember { StartScreen.entries.firstOrNull { it.name.equals(name?.substringBefore('-'), ignoreCase = true) } ?: StartScreen.Home }
    var ready by remember { mutableStateOf(false) }
    val defaults = NSUserDefaults.standardUserDefaults
    val demoVideo = remember { if (defaults.boolForKey("demovideo")) NSBundle.mainBundle.pathForResource("demo-video", "mp4") else null }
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
            } else if (name == "analyse") {
                // the full flow on a test video from the bundle (phase 9c-2): pick, find rider, analyse with progress, the player, save as a session
                gallery.galleryOpen = true
                ready = true // show the screen right away: the screenshots are exactly of what is visible during the analysis
                runAnalyseDemo(gallery, store, defaults)
            } else if (demo) {
                val t0 = nl.roeicoach.ui.elapsedMs()
                val ids = DemoData.seed(store)
                logInfo("RoeiCoach", "DEMO_SEEDED ms=${nl.roeicoach.ui.elapsedMs() - t0}")
                when (name) {
                    "sessions" -> sessions.open = true
                    "report" -> { sessions.open = true; sessions.openSession(ids[0]) }
                    "report-erg" -> { sessions.open = true; sessions.openSession(ids[2]) }
                    "gallery" -> gallery.galleryOpen = true
                    "player" -> store.open(ids[0])?.let { o -> gallery.showResult(demoVideo ?: o.entity.videoUri, o.result); gallery.galleryOpen = true }
                    "crew" -> store.openCrew(ids[3])?.let { c -> gallery.showCrew(c.entity.videoUri, c.crew, ids[3], c.entity.boatType ?: ""); gallery.galleryOpen = true }
                    "erg" -> { erg.sessionMode = true; erg.screenOpen = true; erg.choice = ErgChoice.DEMO_PM5; erg.connect(null) }
                }
            } else when (name) {
                "sessions" -> sessions.open = true
                "gallery" -> gallery.galleryOpen = true
                "erg" -> { erg.sessionMode = true; erg.screenOpen = true }
            }
            if (demoVideo != null && name == "player") driveDemoPlayer(gallery, playUri.ifEmpty { demoVideo }, defaults)
        } catch (t: Throwable) {
            logError("RoeiCoach", "start van het scherm '$name' mislukt", t)
        }
        ready = true
        logInfo("RoeiCoach", "DEMO_READY screen=$name")
        // alleen voor de CI: de videokiezer tonen (de CI zet met `simctl addmedia` een video in de bibliotheek van de simulator)
        if (defaults.boolForKey("demopicker")) {
            gallery.galleryOpen = true
            delay(1500)
            showIosVideoPicker { gallery.onVideoPicked(it) }
        }
    }
    CompositionLocalProvider(LocalVideoSurface provides iosVideoSurface) { RoeiCoachTheme {
        if (!ready) androidx.compose.material3.Text("Nepdata laden…", modifier = androidx.compose.ui.Modifier.padding(64.dp))
        else AppNav(
            version = version, settings = settings, gallery = gallery, sessions = sessions, erg = erg,
            bluetooth = { IosBluetoothAccess },
            slots = NavSlots(onOpenUrl = { url, _ -> NSURL.URLWithString(url)?.let { UIApplication.sharedApplication.openURL(it, options = emptyMap<Any?, Any?>(), completionHandler = null) } }),
            startScreen = start,
        )
    } }
}

/** Alleen voor de CI: tempo, zoeken en afspelen op de speler van de demo-video (zie `IosApp`); schrijft de uitkomst in de console. */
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
