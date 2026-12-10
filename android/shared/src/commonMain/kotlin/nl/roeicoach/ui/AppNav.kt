package nl.roeicoach.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import nl.roeicoach.erg.BluetoothAccess
import nl.roeicoach.erg.ErgScreen
import nl.roeicoach.erg.ErgViewModel
import nl.roeicoach.gallery.GalleryScreen
import nl.roeicoach.gallery.GalleryState
import nl.roeicoach.gallery.GalleryViewModel
import nl.roeicoach.gallery.VideoPlayer
import nl.roeicoach.sessions.SessionsScreen
import nl.roeicoach.sessions.SessionsViewModel

/**
 * Wat een platform zelf invult in de gedeelde navigatie. Alles is optioneel: `null` betekent "niet beschikbaar op dit platform" (op iOS: Live, drone, de erg-camera en het
 * debug-testscherm; de knop is dan uitgeschakeld of weg).
 */
class NavSlots(
    /** Heeft Live (camera) zijn eigen toestand en beeld in :app? `liveOpen` zegt of het scherm nu open is; `live` tekent het; `onLive` opent het. */
    val liveOpen: Boolean = false,
    val live: (@Composable (onAnalyse: (Long) -> Unit) -> Unit)? = null,
    val onLive: (() -> Unit)? = null,
    /** De drone-weergave in de galerij (bovenaanzicht). */
    val drone: (@Composable (s: GalleryState.DroneDone, player: VideoPlayer, onClose: () -> Unit) -> Unit)? = null,
    /** De camera-fase van de Ergometer-stand (Live met erg-HUD). */
    val ergCamera: (@Composable (onBack: () -> Unit, onAnalysis: (Long?) -> Unit) -> Unit)? = null,
    /** Het debug-testscherm voor de ergometer (alleen debuggable Android). */
    val ergDebug: (@Composable (onBack: () -> Unit) -> Unit)? = null,
    val onOpenUrl: (url: String, failedMessage: String) -> Unit = { _, _ -> },
)

/** Scherm waarmee de app (op iOS voor de CI-schermafdrukken) direct begint. */
enum class StartScreen { Home, Help, Settings, Sessions, Report, Gallery, Player, Crew, Erg }

/**
 * De navigatieketen van de app, gelijk voor Android en iOS: geen bibliotheek maar een rij `if`s op de vlaggen in de ViewModels (zoals sinds de eerste versie).
 * Volgorde van boven naar beneden: Ergometer, Live, Galerij (met speler en ploegscherm), Sessies (met het rapport), Instellingen, Help, Home.
 */
@Composable
fun AppNav(
    version: String, settings: AppSettings, gallery: GalleryViewModel, sessions: SessionsViewModel, erg: ErgViewModel,
    bluetooth: @Composable (onResult: () -> Unit) -> BluetoothAccess, slots: NavSlots = NavSlots(), startScreen: StartScreen = StartScreen.Home,
) {
    var settingsOpen by rememberSaveable { mutableStateOf(startScreen == StartScreen.Settings) }
    var helpOpen by rememberSaveable { mutableStateOf(startScreen == StartScreen.Help) }
    if (erg.screenOpen) {
        ErgScreen(
            erg, settings, bluetooth, slots.ergCamera, onBack = { erg.screenOpen = false },
            onAnalysis = { id -> erg.screenOpen = false; sessions.open = true; if (id != null) sessions.analyse(id) },
        )
    } else if (erg.open && slots.ergDebug != null) {
        slots.ergDebug.invoke { erg.open = false }
    } else if (slots.liveOpen && slots.live != null) {
        slots.live.invoke { id -> sessions.open = true; sessions.analyse(id) }
    } else if (gallery.galleryOpen) {
        GalleryScreen(gallery, onBack = { gallery.galleryOpen = false }, drone = slots.drone)
    } else if (sessions.open) {
        SessionsScreen(sessions, gallery, onBack = { sessions.open = false })
    } else if (settingsOpen) {
        SettingsScreen(
            settings, onBack = { settingsOpen = false }, onUseGpuChanged = { gallery.useGpu = it },
            onErgDebug = if (slots.ergDebug != null) ({ erg.sessionMode = false; erg.open = true }) else null,
        )
    } else if (helpOpen) {
        HelpScreen(version = version, onBack = { helpOpen = false }, onOpenUrl = slots.onOpenUrl)
    } else {
        HomeScreen(
            version = version,
            onGallery = { gallery.galleryOpen = true }, onLive = slots.onLive, onAnalysis = { sessions.open = true },
            onSettings = { settingsOpen = true }, onHelp = { helpOpen = true }, onErg = { erg.sessionMode = true; erg.screenOpen = true },
        )
    }
}
