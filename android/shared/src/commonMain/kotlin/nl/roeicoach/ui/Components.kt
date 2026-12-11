package nl.roeicoach.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import nl.roeicoach.core.TrailMode
import nl.roeicoach.shared.resources.Res
import nl.roeicoach.shared.resources.back
import nl.roeicoach.shared.resources.trail_back
import nl.roeicoach.shared.resources.trail_hand
import nl.roeicoach.shared.resources.trail_normal
import org.jetbrains.compose.resources.stringResource

/*
 * Shared building blocks, so that every screen looks the same:
 * - cards in the style of version 0.4.1 (rounded corners 16 dp, border of 1 dp, 16 dp inner padding, title titleMedium);
 * - a screen header with back arrow (48 dp) and title headlineSmall;
 * - buttons at least 48 dp high (preferred action filled, the rest outlined);
 * - chips with a line of text that never wraps (the row wraps, not the label).
 * Type scale (see Theme.kt): headlineSmall = screen title, titleMedium = card title, bodyMedium = text, bodySmall = explanation, labelMedium = label.
 */

val MIN_TOUCH = 48.dp

/** Text of a tracking mode (Normaal, Hand, Rug). */
@Composable
fun trailLabel(m: TrailMode): String = stringResource(when (m) { TrailMode.Normal -> Res.string.trail_normal; TrailMode.Hand -> Res.string.trail_hand; TrailMode.Back -> Res.string.trail_back })

/** Card in the 0.4.1 style. `accent` draws a coloured border (for example the colour of a seat). */
@Composable
fun AppCard(title: String? = null, hint: String? = null, modifier: Modifier = Modifier, accent: Color? = null, content: @Composable () -> Unit) {
    Card(
        modifier = modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = if (accent != null) BorderStroke(2.dp, accent) else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (title != null) Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (hint != null) Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            content()
        }
    }
}

/** Screen header: back arrow on the left, title, and on the right optional extra actions (icon buttons). */
@Composable
fun ScreenHeader(title: String, onBack: (() -> Unit)?, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit = {}) {
    Row(modifier = modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        if (onBack != null) AppIconButton(UiIcons.ArrowBack, stringResource(Res.string.back), onBack)
        Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        actions()
    }
}

/** Icon button of 48 dp with a content description (for screen readers). */
@Composable
fun AppIconButton(icon: ImageVector, description: String, onClick: () -> Unit, modifier: Modifier = Modifier, tint: Color = MaterialTheme.colorScheme.onSurface) {
    IconButton(onClick = onClick, modifier = modifier.size(MIN_TOUCH)) { Icon(icon, contentDescription = description, tint = tint) }
}

@Composable
fun AppButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) =
    Button(onClick = onClick, modifier = modifier.heightIn(min = MIN_TOUCH), enabled = enabled, content = content)

@Composable
fun AppOutlinedButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) =
    OutlinedButton(onClick = onClick, modifier = modifier.heightIn(min = MIN_TOUCH), enabled = enabled, content = content)

/** Choice chip: the label never wraps (one line); in a FlowRow the whole chip jumps to the next line. */
@Composable
fun AppChip(selected: Boolean, onClick: () -> Unit, label: String, modifier: Modifier = Modifier, color: Color = Color.Unspecified, bold: Boolean = false, enabled: Boolean = true) {
    FilterChip(
        selected = selected, onClick = onClick, enabled = enabled, modifier = modifier,
        label = { Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false, color = color, fontWeight = if (bold) FontWeight.Bold else null) },
    )
}

/** Action chip (not a choice): the same size and the same single-line rule as [AppChip]. */
@Composable
fun AppActionChip(onClick: () -> Unit, label: String, modifier: Modifier = Modifier) {
    AssistChip(onClick = onClick, modifier = modifier, label = { Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false) })
}
