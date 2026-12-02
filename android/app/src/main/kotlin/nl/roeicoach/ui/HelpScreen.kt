package nl.roeicoach.ui

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import nl.roeicoach.R

/** Korte hulp (camerapositie, aantikken, wat banden en ≈ betekenen) en "Over" met versie en privacylink. Tekst volgt de website (/hulp). */
@Composable
fun HelpScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    BackHandler(onBack = onBack)
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(modifier = Modifier.safeDrawingPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
            ScreenHeader(stringResource(R.string.help_title), onBack)
            Column(modifier = Modifier.widthIn(max = 640.dp).verticalScroll(rememberScrollState()).padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.help_lead), style = MaterialTheme.typography.bodyMedium)
                AppCard(stringResource(R.string.help_camera_title)) {
                    for (r in listOf(R.string.help_camera_1, R.string.help_camera_2, R.string.help_camera_3, R.string.help_camera_4)) Text("• " + stringResource(r), style = MaterialTheme.typography.bodyMedium)
                }
                AppCard(stringResource(R.string.help_tap_title)) { Text(stringResource(R.string.help_tap_text), style = MaterialTheme.typography.bodyMedium) }
                AppCard(stringResource(R.string.help_read_title)) {
                    for ((t, x) in listOf(
                        R.string.help_read_band_t to R.string.help_read_band, R.string.help_read_dot_t to R.string.help_read_dot, R.string.help_read_approx_t to R.string.help_read_approx,
                        R.string.help_read_color_t to R.string.help_read_color, R.string.help_read_blade_t to R.string.help_read_blade,
                    )) {
                        val term = stringResource(t) + ": "
                        val body = stringResource(x)
                        Text(buildAnnotatedString { withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(term) }; append(body) }, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                AppCard(stringResource(R.string.help_erg_title)) {
                    for (id in listOf(R.string.help_erg_what, R.string.help_erg_how, R.string.help_erg_pm5, R.string.help_erg_ftms)) Text(stringResource(id), style = MaterialTheme.typography.bodyMedium)
                    Text(stringResource(R.string.erg_disclaimer), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                AppCard(stringResource(R.string.help_share_title)) { Text(stringResource(R.string.help_share_text), style = MaterialTheme.typography.bodyMedium) }
                AppCard(stringResource(R.string.about_title), hint = stringResource(R.string.about_version, remember(ctx) { appVersion(ctx) })) {
                    Text(stringResource(R.string.about_text), style = MaterialTheme.typography.bodyMedium)
                    val url = stringResource(R.string.about_privacy_url)
                    val failed = stringResource(R.string.about_privacy_open_failed)
                    AppOutlinedButton(onClick = {
                        try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (_: Exception) { Toast.makeText(ctx, failed, Toast.LENGTH_LONG).show() }
                    }) { Text(stringResource(R.string.about_privacy)) }
                    Text(stringResource(R.string.about_privacy_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
