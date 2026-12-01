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

    val ArrowBack: ImageVector by lazy { pathIcon("ArrowBack", "M20 11H7.83l5.59-5.59L12 4l-8 8 8 8 1.41-1.41L7.83 13H20v-2z") }
    val Info: ImageVector by lazy {
        pathIcon("Info", "M11 7h2v2h-2zM11 11h2v6h-2zM12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zM12 20c-4.41 0-8-3.59-8-8s3.59-8 8-8 8 3.59 8 8-3.59 8-8 8z")
    }
    val Settings: ImageVector by lazy {
        pathIcon("Settings", "M19.14 12.94c.04-.3.06-.61.06-.94 0-.32-.02-.64-.07-.94l2.03-1.58c.18-.14.23-.41.12-.61l-1.92-3.32c-.12-.22-.37-.29-.59-.22l-2.39.96c-.5-.38-1.03-.7-1.62-.94l-.36-2.54c-.04-.24-.24-.41-.48-.41h-3.84c-.24 0-.43.17-.47.41l-.36 2.54c-.59.24-1.13.57-1.62.94l-2.39-.96c-.22-.08-.47 0-.59.22L2.74 8.87c-.12.21-.08.47.12.61l2.03 1.58c-.05.3-.09.63-.09.94s.02.64.07.94l-2.03 1.58c-.18.14-.23.41-.12.61l1.92 3.32c.12.22.37.29.59.22l2.39-.96c.5.38 1.03.7 1.62.94l.36 2.54c.05.24.24.41.48.41h3.84c.24 0 .44-.17.47-.41l.36-2.54c.59-.24 1.13-.56 1.62-.94l2.39.96c.22.08.47 0 .59-.22l1.92-3.32c.12-.22.07-.47-.12-.61l-2.01-1.58zM12 15.6c-1.98 0-3.6-1.62-3.6-3.6s1.62-3.6 3.6-3.6 3.6 1.62 3.6 3.6-1.62 3.6-3.6 3.6z")
    }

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
