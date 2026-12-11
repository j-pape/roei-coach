package nl.roeicoach.gallery

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import nl.roeicoach.shared.resources.Res
import nl.roeicoach.shared.resources.gallery_other
import nl.roeicoach.shared.resources.viewer_note
import nl.roeicoach.shared.resources.viewer_title
import nl.roeicoach.ui.AppOutlinedButton
import nl.roeicoach.ui.LocalVideoSurface
import nl.roeicoach.ui.ScreenHeader
import nl.roeicoach.video.RepeatKind
import org.jetbrains.compose.resources.stringResource

/**
 * De gekozen video zonder analyse (platforms die nog niet kunnen analyseren: iOS tot 9c-2): afspelen, scrubben, herhalen en tempo, met dezelfde bediening en zoekbalk
 * als [PlayerScreen], zonder skelet. De speler leeft in de ViewModel (zie [GalleryViewModel.playerFor]).
 */
@Composable
fun ViewerScreen(s: GalleryState.Viewing, player: VideoPlayer, onClose: () -> Unit, onOther: () -> Unit) {
    var position by remember { mutableDoubleStateOf(player.positionMs / 1000.0) }
    var playing by remember { mutableStateOf(player.isPlaying) }
    var speedIndex by remember { mutableIntStateOf(SPEEDS.indexOfFirst { it == player.speed }.coerceAtLeast(0)) }
    var repeatAll by remember { mutableStateOf(player.repeatAll) }
    LaunchedEffect(repeatAll) { player.repeatAll = repeatAll }
    val scrub = rememberScrub(player)
    LaunchedEffect(player) {
        while (true) {
            withFrameNanos { }
            position = scrub.displayMs(player.positionMs) / 1000.0
            playing = player.isPlaying
        }
    }
    val duration = s.video.durationSec
    val surface = LocalVideoSurface.current
    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ScreenHeader(s.name ?: stringResource(Res.string.viewer_title), onClose)
        surface(player, Modifier.fillMaxWidth().aspectRatio(s.video.width.toFloat() / s.video.height).background(Color.Black))
        SeekBar(scrub, position, duration, emptyList(), { position = it })
        Controls(
            player, playing, position, duration, speedIndex, { speedIndex = it }, if (repeatAll) RepeatKind.All else RepeatKind.Off,
            { repeatAll = !repeatAll },
        )
        Text(stringResource(Res.string.viewer_note), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        AppOutlinedButton(onClick = onOther, modifier = Modifier.fillMaxWidth()) { Text(stringResource(Res.string.gallery_other)) }
    }
}
