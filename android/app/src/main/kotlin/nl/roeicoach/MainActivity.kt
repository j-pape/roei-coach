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
import nl.roeicoach.erg.ErgDebugScreen
import nl.roeicoach.erg.ErgLiveHooks
import nl.roeicoach.erg.ErgViewModel
import nl.roeicoach.gallery.DebugAutoRun
import nl.roeicoach.gallery.ExoVideoPlayer
import nl.roeicoach.gallery.GalleryViewModel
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

/** ViewModels die een `Application` nodig hebben via een eigen constructorfunctie (de gedeelde ViewModels in :shared zijn gewone `ViewModel`s zonder Android-types). */
private inline fun <reified T : ViewModel> ComponentActivity.vm(crossinline make: () -> T) = viewModels<T> {
    object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <V : ViewModel> create(modelClass: Class<V>): V = make() as V
    }
}

class MainActivity : ComponentActivity() {
    private val gallery: GalleryViewModel by vm { GalleryViewModel(application) }
    private val live: LiveViewModel by viewModels()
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
                            live = { onAnalyse -> LiveScreen(live, onBack = { live.exit(); live.liveOpen = false }, onAnalyse = { id -> live.exit(); live.liveOpen = false; onAnalyse(id) }) },
                            onLive = { live.liveOpen = true },
                            drone = { s, player, onClose -> DroneScreen(s, (player as ExoVideoPlayer).exo, onClose = onClose, vm = gallery) },
                            ergCamera = { onBack, onAnalysis ->
                                LiveScreen(live, onBack = { live.exit(); onBack() }, erg = ErgLiveHooks(erg, onAnalysis = { id -> live.exit(); onAnalysis(id) }))
                            },
                            ergDebug = if (debuggable) ({ onBack -> ErgDebugScreen(erg, onBack = onBack) }) else null,
                            onOpenUrl = ::openUrl,
                        ),
                    )
                }
            }
        }
    }

    /** De privacylink in de browser openen; lukt dat niet (geen browser), dan een melding. */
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

    /** Alleen debuggable builds: `--es debug_crew_open <sessie-id>` opent een bewaarde ploegsessie direct in het ploegscherm. */
    private fun debugCrewOpen(intent: Intent) {
        if (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE == 0) return
        // `--es debug_erg_attach <sessie-id> [--es debug_erg_kind pm5|ftms] [--es debug_erg_offset 0.25]`: koppelt een demo-erg-log dat op de video-inpikken van die sessie past
        nl.roeicoach.erg.ErgDebugAttach.handle(this, intent)
        // `--es debug_erg pm5demo|wrdemo|open`: opent het ergometer-testscherm (bij de demo's meteen verbonden); `flow`: de Ergometer-stand (kies zelf het apparaat)
        intent.getStringExtra("debug_erg")?.let { mode ->
            erg.sessionMode = mode == "flow"
            if (mode == "flow") erg.screenOpen = true else erg.open = true
            when (mode) {
                "pm5demo" -> { erg.choice = nl.roeicoach.erg.ErgChoice.DEMO_PM5; erg.connect(null) }
                "wrdemo" -> { erg.choice = nl.roeicoach.erg.ErgChoice.DEMO_WATERROWER; erg.connect(null) }
            }
        }
        intent.getStringExtra("debug_crew_open")?.toLongOrNull()?.let { sessions.openCrew(gallery, it) }
        // `--es debug_drone_open <sessie-id>`: opent een bewaarde drone-sessie (bovenaanzicht) direct in het droneresultaat
        intent.getStringExtra("debug_drone_open")?.toLongOrNull()?.let { sessions.openDrone(gallery, it) }
        // `--es debug_render_pdf <bestand.pdf>`: rendert elke pagina naar export/pdfpage-<n>.png (voor het oog; PdfRenderer)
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
                } catch (e: Throwable) { android.util.Log.e("RoeiCoach", "pdf renderen mislukt", e) }
            }.start()
        }
    }
}
