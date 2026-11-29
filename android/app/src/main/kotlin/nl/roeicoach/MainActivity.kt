package nl.roeicoach

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import nl.roeicoach.ui.HomeScreen
import nl.roeicoach.ui.theme.RoeiCoachTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            RoeiCoachTheme {
                HomeScreen()
            }
        }
    }
}
