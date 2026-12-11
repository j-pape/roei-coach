package nl.roeicoach.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * The foot stretcher symbol on buttons: a shoe from the side (sole, heel, toe and two lace strokes), 2 dp line icon on 24 dp
 * (same line width as the other icons); the colour comes from the surrounding button (Icon tint).
 */
val FootIcon: ImageVector by lazy {
    ImageVector.Builder("Voet", 24.dp, 24.dp, 24f, 24f).apply {
        // shoe: collar, heel, sole and toe
        path(fill = null, stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
            moveTo(4f, 4f); horizontalLineTo(10f); verticalLineTo(9f)
            lineTo(14f, 11f); lineTo(19f, 12.5f)
            quadTo(21f, 13f, 21f, 15f); verticalLineTo(18f); horizontalLineTo(3f); verticalLineTo(5f)
            quadTo(3f, 4f, 4f, 4f); close()
        }
        // lace strokes
        path(fill = null, stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round) {
            moveTo(12.5f, 8.5f); lineTo(14.5f, 6.8f)
            moveTo(15f, 10f); lineTo(17f, 8.3f)
        }
        // sole
        path(fill = null, stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round) {
            moveTo(3f, 21f); horizontalLineTo(21f)
        }
    }.build()
}

/** The foot stretcher on the image: a crosshair (circle, four short strokes crossing the circle and a centre point). `r` is the radius of the circle. */
fun DrawScope.drawTarget(color: Color, c: Offset, r: Float, width: Float) {
    drawCircle(color, r, c, style = Stroke(width))
    val a = r * 0.45f
    val b = r * 1.7f
    drawLine(color, Offset(c.x - b, c.y), Offset(c.x - a, c.y), width)
    drawLine(color, Offset(c.x + a, c.y), Offset(c.x + b, c.y), width)
    drawLine(color, Offset(c.x, c.y - b), Offset(c.x, c.y - a), width)
    drawLine(color, Offset(c.x, c.y + a), Offset(c.x, c.y + b), width)
    drawCircle(color, width * 0.9f, c)
}
