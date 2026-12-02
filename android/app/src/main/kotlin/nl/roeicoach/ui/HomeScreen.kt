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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import nl.roeicoach.R
import nl.roeicoach.gallery.PlayerIcons

/** Startscherm: de drie standen (Live, Opname analyseren, Analyse), met rechtsboven instellingen en hulp. */
@Composable
fun HomeScreen(onGallery: () -> Unit = {}, onLive: () -> Unit = {}, onAnalysis: () -> Unit = {}, onSettings: () -> Unit = {}, onHelp: () -> Unit = {}, onErg: () -> Unit = {}) {
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(modifier = Modifier.safeDrawingPadding().fillMaxSize()) {
            Row(modifier = Modifier.align(Alignment.TopEnd).padding(horizontal = 8.dp, vertical = 4.dp)) {
                AppIconButton(PlayerIcons.Settings, stringResource(R.string.cd_settings), onSettings)
                AppIconButton(PlayerIcons.Info, stringResource(R.string.cd_help), onHelp)
            }
            Column(
                modifier = Modifier.align(Alignment.Center).widthIn(max = 520.dp).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 56.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Image(painterResource(R.drawable.logo_merk), contentDescription = null, modifier = Modifier.size(92.dp))
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineLarge)
                Text(stringResource(R.string.home_title), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                ModeButton(R.string.mode_live, R.string.mode_live_desc, onLive)
                ModeButton(R.string.mode_gallery, R.string.mode_gallery_desc, onGallery)
                ModeButton(R.string.mode_erg, R.string.mode_erg_desc, onErg)
                ModeButton(R.string.mode_analysis, R.string.mode_analysis_desc, onAnalysis)
            }
            val ctx = LocalContext.current
            val version = remember(ctx) { appVersion(ctx) }
            Text(stringResource(R.string.home_version, version), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.align(Alignment.BottomCenter).padding(8.dp))
        }
    }
}

fun appVersion(ctx: android.content.Context): String = try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "" } catch (_: Exception) { "" }

@Composable
private fun ModeButton(title: Int, description: Int, onClick: () -> Unit = {}) {
    AppButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(vertical = 8.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(description), style = MaterialTheme.typography.bodySmall, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
    }
}
