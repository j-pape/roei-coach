package nl.roeicoach.gallery

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/** Material-pictogrammen (Apache 2.0, 24 dp) als vectoren, zodat de zware material-icons-extended niet nodig is. */
object PlayerIcons {
    private fun icon(name: String, build: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit): ImageVector =
        ImageVector.Builder(name = name, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
            .path(fill = SolidColor(Color.Black), pathBuilder = build).build()

    val PlayArrow: ImageVector by lazy {
        icon("PlayArrow") { moveTo(8f, 5f); verticalLineToRelative(14f); lineToRelative(11f, -7f); close() }
    }
    val Pause: ImageVector by lazy {
        icon("Pause") {
            moveTo(6f, 19f); horizontalLineToRelative(4f); verticalLineTo(5f); horizontalLineTo(6f); verticalLineToRelative(14f); close()
            moveTo(14f, 5f); verticalLineToRelative(14f); horizontalLineToRelative(4f); verticalLineTo(5f); horizontalLineToRelative(-4f); close()
        }
    }
    private fun pathIcon(name: String, d: String): ImageVector =
        ImageVector.Builder(name = name, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
            .addPath(pathData = androidx.compose.ui.graphics.vector.addPathNodes(d), fill = SolidColor(Color.Black)).build()

    // ArrowBack, Info en Settings wonen sinds fase 9b-2 in :shared (nl.roeicoach.ui.UiIcons)
    val ArrowBack: ImageVector get() = nl.roeicoach.ui.UiIcons.ArrowBack
    val Info: ImageVector get() = nl.roeicoach.ui.UiIcons.Info
    val Settings: ImageVector get() = nl.roeicoach.ui.UiIcons.Settings

    val Repeat: ImageVector by lazy { icon("Repeat") { repeatPath() } }
    val RepeatOne: ImageVector by lazy {
        icon("RepeatOne") {
            repeatPath()
            moveTo(13f, 15f); verticalLineTo(9f); horizontalLineToRelative(-1f); lineToRelative(-2f, 1f); verticalLineToRelative(1f); horizontalLineToRelative(1.5f); verticalLineToRelative(4f); horizontalLineTo(13f); close()
        }
    }

    private fun androidx.compose.ui.graphics.vector.PathBuilder.repeatPath() {
        moveTo(7f, 7f); horizontalLineToRelative(10f); verticalLineToRelative(3f); lineToRelative(4f, -4f); lineToRelative(-4f, -4f); verticalLineToRelative(3f)
        horizontalLineTo(5f); verticalLineToRelative(6f); horizontalLineToRelative(2f); verticalLineTo(7f); close()
        moveTo(17f, 17f); horizontalLineTo(7f); verticalLineToRelative(-3f); lineToRelative(-4f, 4f); lineToRelative(4f, 4f); verticalLineToRelative(-3f)
        horizontalLineToRelative(12f); verticalLineToRelative(-6f); horizontalLineToRelative(-2f); verticalLineToRelative(4f); close()
    }
}
