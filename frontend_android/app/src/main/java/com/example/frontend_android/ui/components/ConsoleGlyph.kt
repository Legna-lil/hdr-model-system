package com.example.frontend_android.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

internal enum class ConsoleGlyph { Pen, History, Account }

@Composable
internal fun ConsoleIcon(glyph: ConsoleGlyph, modifier: Modifier = Modifier) {
    val color = LocalContentColor.current
    Canvas(modifier.size(22.dp)) {
        val unit = size.minDimension / 24
        val stroke = Stroke(unit * 1.7f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun point(x: Int, y: Int) = Offset(x * unit, y * unit)
        fun line(x1: Int, y1: Int, x2: Int, y2: Int) =
            drawLine(color, point(x1, y1), point(x2, y2), stroke.width, StrokeCap.Round)
        when (glyph) {
            ConsoleGlyph.Pen -> {
                val pen = Path().apply {
                    moveTo(4 * unit, 20 * unit)
                    lineTo(5 * unit, 15 * unit)
                    lineTo(16 * unit, 4 * unit)
                    lineTo(20 * unit, 8 * unit)
                    lineTo(9 * unit, 19 * unit)
                    close()
                }
                drawPath(pen, color, style = stroke)
                line(13, 7, 17, 11)
            }
            ConsoleGlyph.History -> {
                drawRoundRect(color, point(5, 3), Size(14 * unit, 18 * unit), CornerRadius(3 * unit), style = stroke)
                line(9, 9, 15, 9)
                line(9, 13, 15, 13)
                line(9, 17, 13, 17)
            }
            ConsoleGlyph.Account -> {
                drawCircle(color, 4 * unit, point(12, 8), style = stroke)
                drawArc(color, 180f, 180f, false, point(4, 15), Size(16 * unit, 10 * unit), style = stroke)
            }
        }
    }
}
