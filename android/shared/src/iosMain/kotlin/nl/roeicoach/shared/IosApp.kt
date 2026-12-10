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
import nl.roeicoach.gallery.GalleryViewModel
import nl.roeicoach.gallery.copyPickedVideo
import nl.roeicoach.gallery.iosVideoSurface
import nl.roeicoach.gallery.showIosVideoPicker
import nl.roeicoach.sessions.SessionsViewModel
import nl.roeicoach.ui.AppNav
import nl.roeicoach.ui.AppSettings
import nl.roeicoach.ui.IosPlatformContext
import nl.roeicoach.ui.LocalVideoSurface
import nl.roeicoach.ui.NavSlots
import nl.roeicoach.ui.StartScreen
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
 * Wat nog geen iOS-code heeft (video kiezen en afspelen, analyseren, pdf en delen, camera, Bluetooth) staat uitgeschakeld of meldt dat het nog niet kan; zie `IosHosts`.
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
            if (demoVideo != null && !demo && name == "player") {
                gallery.showResult(demoVideo, DemoData.analyse("Demo 20 spm", 20.0))
                gallery.galleryOpen = true
            } else if (demoVideo != null && name == "pick") {
                // dezelfde kopieerstap als de videokiezer (naar Application Support/videos), daarna de gewone stroom na het kiezen
                val copied = copyPickedVideo(NSURL.fileURLWithPath(demoVideo)) ?: error("kopiëren van de demo-video mislukt")
                playUri = copied
                gallery.galleryOpen = true
                gallery.onVideoPicked(copied)
                repeat(300) { if (gallery.state.value !is GalleryState.Viewing) delay(100) }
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
            if (demoVideo != null && (name == "player" || name == "pick")) driveDemoPlayer(gallery, playUri.ifEmpty { demoVideo }, defaults)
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
    if (defaults.boolForKey("demoplay")) {
        val from = p.positionMs
        p.play()
        delay(3000)
        logInfo("RoeiCoach", "DEMO_PLAY from_ms=$from to_ms=${p.positionMs} playing=${p.isPlaying} speed=${p.speed}")
    }
}
