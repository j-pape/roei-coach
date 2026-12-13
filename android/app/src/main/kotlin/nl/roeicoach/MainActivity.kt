package nl.roeicoach

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import nl.roeicoach.drone.DroneScreen
import nl.roeicoach.erg.ErgBlock
import nl.roeicoach.erg.ErgDebugScreen
import nl.roeicoach.erg.ErgPermissions
import nl.roeicoach.erg.ErgLiveHooks
import nl.roeicoach.erg.ErgViewModel
import nl.roeicoach.gallery.DebugAutoRun
import nl.roeicoach.gallery.ExoVideoPlayer
import nl.roeicoach.gallery.GalleryViewModel
import nl.roeicoach.live.AndroidLiveHost
import nl.roeicoach.live.AndroidLivePlatform
import nl.roeicoach.live.LiveScreen
import nl.roeicoach.live.LiveViewModel
import nl.roeicoach.sessions.SessionsDebug
import nl.roeicoach.sessions.SessionsViewModel
import nl.roeicoach.ui.AndroidPlatformActions
import nl.roeicoach.ui.AppNav
import nl.roeicoach.ui.AppSettings
import nl.roeicoach.ui.LocalPlatformActions
import nl.roeicoach.ui.LocalVideoSurface
import nl.roeicoach.ui.NavSlots
import nl.roeicoach.ui.androidVideoSurface
import nl.roeicoach.ui.appVersion
import nl.roeicoach.ui.rememberAndroidBluetoothAccess
import nl.roeicoach.ui.theme.RoeiCoachTheme

/** ViewModels that need an `Application` through their own constructor function (the shared ViewModels in :shared are plain `ViewModel`s without Android types). */
private inline fun <reified T : ViewModel> ComponentActivity.vm(crossinline make: () -> T) = viewModels<T> {
    object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <V : ViewModel> create(modelClass: Class<V>): V = make() as V
    }
}

class MainActivity : ComponentActivity() {
    private val gallery: GalleryViewModel by vm { GalleryViewModel(application) }
    private val live: LiveViewModel by vm { LiveViewModel(AndroidLiveHost(application), AppSettings.get(application)) }
    private val livePlatform by lazy { AndroidLivePlatform(this) }
    private val sessions: SessionsViewModel by vm { SessionsViewModel(application) }
    private val erg: ErgViewModel by vm { ErgViewModel(application) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) nl.roeicoach.live.LiveReplay.handle(this, intent, live)
        if (savedInstanceState == null && DebugAutoRun.handle(this, intent, gallery)) gallery.galleryOpen = true
        if (savedInstanceState == null) { SessionsDebug.handle(this, intent, sessions); if (intent.getStringExtra("debug_session_play") == "1") sessions.debugAutoPlay(gallery) }
        debugCrewOpen(intent)
        setContent {
            RoeiCoachTheme {
                val version = remember { appVersion(this@MainActivity) }
                val debuggable = applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0
                val actions = remember { AndroidPlatformActions(this@MainActivity) }
                CompositionLocalProvider(LocalPlatformActions provides actions, LocalVideoSurface provides androidVideoSurface) {
                    AppNav(
                        version = version, settings = AppSettings.get(this), gallery = gallery, sessions = sessions, erg = erg,
                        bluetooth = { onResult -> rememberAndroidBluetoothAccess(onResult) },
                        slots = NavSlots(
                            liveOpen = live.liveOpen,
                            live = { onAnalyse -> LiveScreen(live, livePlatform, onBack = { live.exit(); live.liveOpen = false }, onAnalyse = { id -> live.exit(); live.liveOpen = false; onAnalyse(id) }) },
                            onLive = { live.liveOpen = true },
                            drone = { s, player, onClose -> DroneScreen(s, (player as ExoVideoPlayer).exo, onClose = onClose, vm = gallery) },
                            ergCamera = { onBack, onAnalysis ->
                                LiveScreen(live, livePlatform, onBack = { live.exit(); onBack() }, erg = ErgLiveHooks(erg, AppSettings.get(this@MainActivity), ErgPermissions.message(this@MainActivity, ErgBlock.NO_PERMISSION), onAnalysis = { id -> live.exit(); onAnalysis(id) }).asLiveMode())
                            },
                            ergDebug = if (debuggable) ({ onBack -> ErgDebugScreen(erg, onBack = onBack) }) else null,
                            onOpenUrl = ::openUrl,
                        ),
                    )
                }
            }
        }
    }

    /** Open the privacy link in the browser; if that fails (no browser), show a message. */
    private fun openUrl(url: String, failedMessage: String) {
        try { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))) } catch (_: Exception) { android.widget.Toast.makeText(this, failedMessage, android.widget.Toast.LENGTH_LONG).show() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        nl.roeicoach.live.LiveReplay.handle(this, intent, live)
        if (DebugAutoRun.handle(this, intent, gallery)) gallery.galleryOpen = true
        SessionsDebug.handle(this, intent, sessions)
        debugCrewOpen(intent)
    }

    /** Debuggable builds only: `--es debug_crew_open <session-id>` opens a saved crew session directly in the crew screen. */
    private fun debugCrewOpen(intent: Intent) {
        if (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE == 0) return
        // `--es debug_erg_attach <session-id> [--es debug_erg_kind pm5|ftms] [--es debug_erg_offset 0.25]`: attaches a demo erg log that fits the video catch of that session
        nl.roeicoach.erg.ErgDebugAttach.handle(this, intent)
        // `--es debug_erg pm5demo|wrdemo|open`: opens the ergometer test screen (connected right away for the demos); `flow`: the Ergometer mode (pick the device yourself)
        intent.getStringExtra("debug_erg")?.let { mode ->
            AppSettings.get(this).updateShowDemoErgs(true) // the demo ergometers are hidden behind a setting; these debug flows need them
            erg.sessionMode = mode == "flow"
            if (mode == "flow") erg.screenOpen = true else erg.open = true
            when (mode) {
                "pm5demo" -> { erg.choice = nl.roeicoach.erg.ErgChoice.DEMO_PM5; erg.connect(null) }
                "wrdemo" -> { erg.choice = nl.roeicoach.erg.ErgChoice.DEMO_WATERROWER; erg.connect(null) }
            }
        }
        intent.getStringExtra("debug_crew_open")?.toLongOrNull()?.let { sessions.openCrew(gallery, it) }
        // `--es debug_drone_open <session-id>`: opens a saved drone session (top view) directly in the drone result
        intent.getStringExtra("debug_drone_open")?.toLongOrNull()?.let { sessions.openDrone(gallery, it) }
        // `--es debug_render_pdf <file.pdf>`: renders every page to export/pdfpage-<n>.png (for visual inspection; PdfRenderer)
        intent.getStringExtra("debug_render_pdf")?.let { path ->
            Thread {
                try {
                    val out = java.io.File(getExternalFilesDir(null), "export").apply { mkdirs() }
                    android.graphics.pdf.PdfRenderer(android.os.ParcelFileDescriptor.open(java.io.File(path), android.os.ParcelFileDescriptor.MODE_READ_ONLY)).use { r ->
                        for (i in 0 until r.pageCount) r.openPage(i).use { pg ->
                            val bmp = android.graphics.Bitmap.createBitmap(pg.width * 2, pg.height * 2, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.WHITE) }
                            pg.render(bmp, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            java.io.File(out, "pdfpage-${i + 1}.png").outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                        }
                        android.util.Log.i("RoeiCoach", "PDF_RENDERED pages=${r.pageCount}")
                    }
                } catch (e: Throwable) { android.util.Log.e("RoeiCoach", "PDF rendering failed", e) }
            }.start()
        }
    }
}
