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
import nl.roeicoach.ui.HomeScreen
import nl.roeicoach.ui.theme.RoeiCoachTheme

class MainActivity : ComponentActivity() {
    private val gallery: GalleryViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null && DebugAutoRun.handle(this, intent, gallery)) gallery.galleryOpen = true
        setContent {
            RoeiCoachTheme {
                if (gallery.galleryOpen) GalleryScreen(gallery, onBack = { gallery.galleryOpen = false }) else HomeScreen(onGallery = { gallery.galleryOpen = true })
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (DebugAutoRun.handle(this, intent, gallery)) gallery.galleryOpen = true
    }
}
