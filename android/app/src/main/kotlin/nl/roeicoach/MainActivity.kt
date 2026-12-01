package nl.roeicoach

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import nl.roeicoach.gallery.DebugAutoRun
import nl.roeicoach.gallery.GalleryScreen
import nl.roeicoach.gallery.GalleryViewModel
import nl.roeicoach.live.LiveScreen
import nl.roeicoach.live.LiveViewModel
import nl.roeicoach.sessions.SessionsDebug
import nl.roeicoach.sessions.SessionsScreen
import nl.roeicoach.sessions.SessionsViewModel
import nl.roeicoach.ui.HelpScreen
import nl.roeicoach.ui.HomeScreen
import nl.roeicoach.ui.SettingsScreen
import nl.roeicoach.ui.theme.RoeiCoachTheme

class MainActivity : ComponentActivity() {
    private val gallery: GalleryViewModel by viewModels()
    private val live: LiveViewModel by viewModels()
    private val sessions: SessionsViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null && !nl.roeicoach.live.LiveBench.handle(this, intent, live)) nl.roeicoach.live.LiveReplay.handle(this, intent, live)
        if (savedInstanceState == null && DebugAutoRun.handle(this, intent, gallery)) gallery.galleryOpen = true
        if (savedInstanceState == null) SessionsDebug.handle(this, intent, sessions)
        debugCrewOpen(intent)
        setContent {
            RoeiCoachTheme {
                var settingsOpen by rememberSaveable { mutableStateOf(false) }
                var helpOpen by rememberSaveable { mutableStateOf(false) }
                if (live.liveOpen) LiveScreen(live, onBack = { live.exit(); live.liveOpen = false })
                else if (gallery.galleryOpen) GalleryScreen(gallery, onBack = { gallery.galleryOpen = false })
                else if (sessions.open) SessionsScreen(sessions, gallery, onBack = { sessions.open = false })
                else if (settingsOpen) SettingsScreen(gallery, onBack = { settingsOpen = false })
                else if (helpOpen) HelpScreen(onBack = { helpOpen = false })
                else HomeScreen(
                    onGallery = { gallery.galleryOpen = true }, onLive = { live.liveOpen = true }, onAnalysis = { sessions.open = true },
                    onSettings = { settingsOpen = true }, onHelp = { helpOpen = true },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (!nl.roeicoach.live.LiveBench.handle(this, intent, live)) nl.roeicoach.live.LiveReplay.handle(this, intent, live)
        if (DebugAutoRun.handle(this, intent, gallery)) gallery.galleryOpen = true
        SessionsDebug.handle(this, intent, sessions)
        debugCrewOpen(intent)
    }

    /** Alleen debuggable builds: `--es debug_crew_open <sessie-id>` opent een bewaarde ploegsessie direct in het ploegscherm. */
    private fun debugCrewOpen(intent: Intent) {
        if (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE == 0) return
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
