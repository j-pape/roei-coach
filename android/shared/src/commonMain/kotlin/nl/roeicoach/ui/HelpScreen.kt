package nl.roeicoach.ui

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
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.Modifier
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import nl.roeicoach.shared.resources.Res
import nl.roeicoach.shared.resources.about_privacy
import nl.roeicoach.shared.resources.about_privacy_note
import nl.roeicoach.shared.resources.about_privacy_open_failed
import nl.roeicoach.shared.resources.about_privacy_url
import nl.roeicoach.shared.resources.about_text
import nl.roeicoach.shared.resources.about_title
import nl.roeicoach.shared.resources.about_version
import nl.roeicoach.shared.resources.erg_disclaimer
import nl.roeicoach.shared.resources.help_camera_1
import nl.roeicoach.shared.resources.help_camera_2
import nl.roeicoach.shared.resources.help_camera_3
import nl.roeicoach.shared.resources.help_camera_4
import nl.roeicoach.shared.resources.help_camera_title
import nl.roeicoach.shared.resources.help_erg_ftms
import nl.roeicoach.shared.resources.help_erg_how
import nl.roeicoach.shared.resources.help_erg_pm5
import nl.roeicoach.shared.resources.help_erg_title
import nl.roeicoach.shared.resources.help_erg_what
import nl.roeicoach.shared.resources.help_lead
import nl.roeicoach.shared.resources.help_read_approx
import nl.roeicoach.shared.resources.help_read_approx_t
import nl.roeicoach.shared.resources.help_read_band
import nl.roeicoach.shared.resources.help_read_band_t
import nl.roeicoach.shared.resources.help_read_blade
import nl.roeicoach.shared.resources.help_read_blade_t
import nl.roeicoach.shared.resources.help_read_color
import nl.roeicoach.shared.resources.help_read_color_t
import nl.roeicoach.shared.resources.help_read_dot
import nl.roeicoach.shared.resources.help_read_dot_t
import nl.roeicoach.shared.resources.help_read_title
import nl.roeicoach.shared.resources.help_share_text
import nl.roeicoach.shared.resources.help_share_title
import nl.roeicoach.shared.resources.help_tap_text
import nl.roeicoach.shared.resources.help_tap_title
import nl.roeicoach.shared.resources.help_title

/** Korte hulp (`onOpenUrl` opent de privacylink in de browser en toont `failedMessage` als dat niet lukt; per platform verschillend) (camerapositie, aantikken, wat banden en ≈ betekenen) en "Over" met versie en privacylink. Tekst volgt de website (/hulp). */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun HelpScreen(version: String, onBack: () -> Unit, onOpenUrl: (url: String, failedMessage: String) -> Unit) {
    BackHandler(onBack = onBack)
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(modifier = Modifier.safeDrawingPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
            ScreenHeader(stringResource(Res.string.help_title), onBack)
            Column(modifier = Modifier.widthIn(max = 640.dp).verticalScroll(rememberScrollState()).padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(Res.string.help_lead), style = MaterialTheme.typography.bodyMedium)
                AppCard(stringResource(Res.string.help_camera_title)) {
                    for (r in listOf(Res.string.help_camera_1, Res.string.help_camera_2, Res.string.help_camera_3, Res.string.help_camera_4)) Text("• " + stringResource(r), style = MaterialTheme.typography.bodyMedium)
                }
                AppCard(stringResource(Res.string.help_tap_title)) { Text(stringResource(Res.string.help_tap_text), style = MaterialTheme.typography.bodyMedium) }
                AppCard(stringResource(Res.string.help_read_title)) {
                    for ((t, x) in listOf(
                        Res.string.help_read_band_t to Res.string.help_read_band, Res.string.help_read_dot_t to Res.string.help_read_dot, Res.string.help_read_approx_t to Res.string.help_read_approx,
                        Res.string.help_read_color_t to Res.string.help_read_color, Res.string.help_read_blade_t to Res.string.help_read_blade,
                    )) {
                        val term = stringResource(t) + ": "
                        val body = stringResource(x)
                        Text(buildAnnotatedString { withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(term) }; append(body) }, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                AppCard(stringResource(Res.string.help_erg_title)) {
                    for (id in listOf(Res.string.help_erg_what, Res.string.help_erg_how, Res.string.help_erg_pm5, Res.string.help_erg_ftms)) Text(stringResource(id), style = MaterialTheme.typography.bodyMedium)
                    Text(stringResource(Res.string.erg_disclaimer), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                AppCard(stringResource(Res.string.help_share_title)) { Text(stringResource(Res.string.help_share_text), style = MaterialTheme.typography.bodyMedium) }
                AppCard(stringResource(Res.string.about_title), hint = stringResource(Res.string.about_version, version)) {
                    Text(stringResource(Res.string.about_text), style = MaterialTheme.typography.bodyMedium)
                    val url = stringResource(Res.string.about_privacy_url)
                    val failed = stringResource(Res.string.about_privacy_open_failed)
                    AppOutlinedButton(onClick = { onOpenUrl(url, failed) }) { Text(stringResource(Res.string.about_privacy)) }
                    Text(stringResource(Res.string.about_privacy_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
