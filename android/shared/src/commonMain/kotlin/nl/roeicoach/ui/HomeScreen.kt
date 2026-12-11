package nl.roeicoach.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.StringResource
import androidx.compose.ui.text.style.TextAlign
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.dp
import nl.roeicoach.shared.resources.Res
import nl.roeicoach.shared.resources.home_unavailable
import nl.roeicoach.shared.resources.logo_merk
import nl.roeicoach.shared.resources.app_name
import nl.roeicoach.shared.resources.cd_help
import nl.roeicoach.shared.resources.cd_settings
import nl.roeicoach.shared.resources.home_title
import nl.roeicoach.shared.resources.home_version
import nl.roeicoach.shared.resources.mode_analysis
import nl.roeicoach.shared.resources.mode_analysis_desc
import nl.roeicoach.shared.resources.mode_erg
import nl.roeicoach.shared.resources.mode_erg_desc
import nl.roeicoach.shared.resources.mode_gallery
import nl.roeicoach.shared.resources.mode_gallery_desc
import nl.roeicoach.shared.resources.mode_live
import nl.roeicoach.shared.resources.mode_live_desc

/**
 * Start screen: the four modes (Live, Analyse recording, Ergometer, Analysis), with settings and help at the top right.
 * A mode with `null` as action is not yet available on this platform (iPhone, phase 9b): the button is then disabled with a short explanation.
 * `version` is the app version (Android: packageManager, iOS: Info.plist).
 */
@Composable
fun HomeScreen(
    version: String, onSettings: () -> Unit, onHelp: () -> Unit,
    onGallery: (() -> Unit)?, onLive: (() -> Unit)?, onAnalysis: (() -> Unit)?, onErg: (() -> Unit)?,
) {
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(modifier = Modifier.safeDrawingPadding().fillMaxSize()) {
            Row(modifier = Modifier.align(Alignment.TopEnd).padding(horizontal = 8.dp, vertical = 4.dp)) {
                AppIconButton(UiIcons.Settings, stringResource(Res.string.cd_settings), onSettings)
                AppIconButton(UiIcons.Info, stringResource(Res.string.cd_help), onHelp)
            }
            Column(
                modifier = Modifier.align(Alignment.Center).widthIn(max = 520.dp).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 56.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Image(painterResource(Res.drawable.logo_merk), contentDescription = null, modifier = Modifier.size(92.dp))
                Text(stringResource(Res.string.app_name), style = MaterialTheme.typography.headlineLarge)
                Text(stringResource(Res.string.home_title), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                ModeButton(Res.string.mode_live, Res.string.mode_live_desc, onLive)
                ModeButton(Res.string.mode_gallery, Res.string.mode_gallery_desc, onGallery)
                ModeButton(Res.string.mode_erg, Res.string.mode_erg_desc, onErg)
                ModeButton(Res.string.mode_analysis, Res.string.mode_analysis_desc, onAnalysis)
            }
            Text(stringResource(Res.string.home_version, version), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.align(Alignment.BottomCenter).padding(8.dp))
        }
    }
}

@Composable
private fun ModeButton(title: StringResource, description: StringResource, onClick: (() -> Unit)?) {
    AppButton(onClick = onClick ?: {}, enabled = onClick != null, modifier = Modifier.fillMaxWidth()) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(vertical = 8.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(if (onClick != null) description else Res.string.home_unavailable), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
        }
    }
}
