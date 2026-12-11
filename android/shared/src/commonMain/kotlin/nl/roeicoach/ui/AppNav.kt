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
 * What a platform fills in itself in the shared navigation. Everything is optional: `null` means "not available on this platform" (on iOS: Live, drone, the erg camera and the
 * debug test screen; the button is then disabled or gone).
 */
class NavSlots(
    /** Does Live (camera) have its own state and view in :app? `liveOpen` says whether the screen is currently open; `live` draws it; `onLive` opens it. */
    val liveOpen: Boolean = false,
    val live: (@Composable (onAnalyse: (Long) -> Unit) -> Unit)? = null,
    val onLive: (() -> Unit)? = null,
    /** The drone view in the gallery (top view). */
    val drone: (@Composable (s: GalleryState.DroneDone, player: VideoPlayer, onClose: () -> Unit) -> Unit)? = null,
    /** The camera phase of the Ergometer mode (Live with erg HUD). */
    val ergCamera: (@Composable (onBack: () -> Unit, onAnalysis: (Long?) -> Unit) -> Unit)? = null,
    /** The debug test screen for the ergometer (debuggable Android only). */
    val ergDebug: (@Composable (onBack: () -> Unit) -> Unit)? = null,
    val onOpenUrl: (url: String, failedMessage: String) -> Unit = { _, _ -> },
)

/** Screen the app (on iOS for the CI screenshots) starts with directly. */
enum class StartScreen { Home, Help, Settings, Sessions, Report, Gallery, Player, Crew, Erg }

/**
 * The navigation chain of the app, the same for Android and iOS: no library but a row of `if`s on the flags in the ViewModels (as since the first version).
 * Order from top to bottom: Ergometer, Live, Gallery (with player and crew screen), Sessions (with the report), Settings, Help, Home.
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
