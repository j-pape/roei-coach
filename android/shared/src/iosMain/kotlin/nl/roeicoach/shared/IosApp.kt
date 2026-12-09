package nl.roeicoach.shared

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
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
import nl.roeicoach.gallery.GalleryViewModel
import nl.roeicoach.sessions.SessionsViewModel
import nl.roeicoach.ui.AppNav
import nl.roeicoach.ui.AppSettings
import nl.roeicoach.ui.IosPlatformContext
import nl.roeicoach.ui.NavSlots
import nl.roeicoach.ui.StartScreen
import nl.roeicoach.ui.logError
import nl.roeicoach.ui.logInfo
import nl.roeicoach.ui.theme.RoeiCoachTheme
import platform.Foundation.NSURL
import platform.UIKit.UIApplication

/**
 * De iOS-app (fase 9b-6): dezelfde navigatieketen als Android (`AppNav`): Home, Galerij (met speler en ploegscherm), Sessies met het rapport, Ergometer, Instellingen en Help.
 * Wat nog geen iOS-code heeft (video kiezen en afspelen, analyseren, pdf en delen, camera, Bluetooth) staat uitgeschakeld of meldt dat het nog niet kan; zie `IosHosts`.
 *
 * Alleen voor de CI en kennismaking: `-demo` wist de opslag en zet er nepsessies in (stokfiguur, in code gemaakt; geen echte beelden), `-screen <naam>` opent dat scherm direct
 * (met `-demo`: `sessions`, `report`, `report-erg`, `gallery`, `player`, `crew`, `erg`).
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
    LaunchedEffect(Unit) {
        try {
            if (demo) {
                val t0 = nl.roeicoach.ui.elapsedMs()
                val ids = DemoData.seed(store)
                logInfo("RoeiCoach", "DEMO_SEEDED ms=${nl.roeicoach.ui.elapsedMs() - t0}")
                when (name) {
                    "sessions" -> sessions.open = true
                    "report" -> { sessions.open = true; sessions.openSession(ids[0]) }
                    "report-erg" -> { sessions.open = true; sessions.openSession(ids[2]) }
                    "gallery" -> gallery.galleryOpen = true
                    "player" -> store.open(ids[0])?.let { o -> gallery.showResult(o.entity.videoUri, o.result); gallery.galleryOpen = true }
                    "crew" -> store.openCrew(ids[3])?.let { c -> gallery.showCrew(c.entity.videoUri, c.crew, ids[3], c.entity.boatType ?: ""); gallery.galleryOpen = true }
                    "erg" -> { erg.sessionMode = true; erg.screenOpen = true; erg.choice = ErgChoice.DEMO_PM5; erg.connect(null) }
                }
            } else when (name) {
                "sessions" -> sessions.open = true
                "gallery" -> gallery.galleryOpen = true
                "erg" -> { erg.sessionMode = true; erg.screenOpen = true }
            }
        } catch (t: Throwable) {
            logError("RoeiCoach", "start van het scherm '$name' mislukt", t)
        }
        ready = true
        logInfo("RoeiCoach", "DEMO_READY screen=$name")
    }
    RoeiCoachTheme {
        if (!ready) androidx.compose.material3.Text("Nepdata laden…", modifier = androidx.compose.ui.Modifier.padding(64.dp))
        else AppNav(
            version = version, settings = settings, gallery = gallery, sessions = sessions, erg = erg,
            bluetooth = { IosBluetoothAccess },
            slots = NavSlots(onOpenUrl = { url, _ -> NSURL.URLWithString(url)?.let { UIApplication.sharedApplication.openURL(it, options = emptyMap<Any?, Any?>(), completionHandler = null) } }),
            startScreen = start,
        )
    }
}
