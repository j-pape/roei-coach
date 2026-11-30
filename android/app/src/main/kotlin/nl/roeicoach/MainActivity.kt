package nl.roeicoach

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import nl.roeicoach.gallery.DebugAutoRun
import nl.roeicoach.gallery.GalleryScreen
import nl.roeicoach.gallery.GalleryViewModel
import nl.roeicoach.live.LiveScreen
import nl.roeicoach.live.LiveViewModel
import nl.roeicoach.sessions.SessionsDebug
import nl.roeicoach.sessions.SessionsScreen
import nl.roeicoach.sessions.SessionsViewModel
import nl.roeicoach.ui.HomeScreen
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
        setContent {
            RoeiCoachTheme {
                if (live.liveOpen) LiveScreen(live, onBack = { live.exit(); live.liveOpen = false })
                else if (gallery.galleryOpen) GalleryScreen(gallery, onBack = { gallery.galleryOpen = false })
                else if (sessions.open) SessionsScreen(sessions, gallery, onBack = { sessions.open = false })
                else HomeScreen(onGallery = { gallery.galleryOpen = true }, onLive = { live.liveOpen = true }, onAnalysis = { sessions.open = true })
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (!nl.roeicoach.live.LiveBench.handle(this, intent, live)) nl.roeicoach.live.LiveReplay.handle(this, intent, live)
        if (DebugAutoRun.handle(this, intent, gallery)) gallery.galleryOpen = true
        SessionsDebug.handle(this, intent, sessions)
    }
}
