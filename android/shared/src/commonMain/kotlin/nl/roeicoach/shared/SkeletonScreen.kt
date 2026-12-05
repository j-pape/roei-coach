package nl.roeicoach.shared

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import nl.roeicoach.shared.resources.Res
import nl.roeicoach.shared.resources.skeleton_body
import nl.roeicoach.shared.resources.skeleton_button
import nl.roeicoach.shared.resources.skeleton_count
import nl.roeicoach.shared.resources.skeleton_title
import org.jetbrains.compose.resources.stringResource

// Minimaal overgenomen uit :app (ui/theme/Theme.kt, huisstijl "Verfijnd klassiek"); het echte thema verhuist in stap 9b-2.
private val LightColors = lightColorScheme(
    primary = Color(0xFF0B5CAD), onPrimary = Color.White,
    background = Color(0xFFF6F9FC), onBackground = Color(0xFF12202E),
    surface = Color.White, onSurface = Color(0xFF12202E),
)
private val DarkColors = darkColorScheme(
    primary = Color(0xFF5CC8FF), onPrimary = Color(0xFF0B2A4A),
    background = Color(0xFF08182A), onBackground = Color(0xFFE6EEF6),
    surface = Color(0xFF0F2236), onSurface = Color(0xFFE6EEF6),
)

/** Walking skeleton: bewijst dat één Compose-scherm met thema, tekst uit Compose Resources en een toestandswijziging op Android én iOS draait. */
@Composable
fun SkeletonScreen() {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            var taps by rememberSaveable { mutableStateOf(0) }
            Column(
                modifier = Modifier.padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(stringResource(Res.string.skeleton_title), style = MaterialTheme.typography.headlineMedium)
                Text(stringResource(Res.string.skeleton_body), style = MaterialTheme.typography.bodyLarge)
                Button(onClick = { taps++ }) { Text(stringResource(Res.string.skeleton_button)) }
                if (taps > 0) Text(stringResource(Res.string.skeleton_count, taps), style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}
