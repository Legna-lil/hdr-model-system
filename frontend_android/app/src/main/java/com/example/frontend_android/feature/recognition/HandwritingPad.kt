package com.example.frontend_android.feature.recognition

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable
fun HandwritingPad(strokes: List<List<InkPoint>>, onBegin: (Float, Float) -> Unit,
                   onMove: (Float, Float) -> Unit, onEnd: () -> Unit, onCancel: () -> Unit,
                   modifier: Modifier = Modifier, sequence: Boolean = false, live: Boolean = false,
                   scattered: Boolean = false) {
    val begin by rememberUpdatedState(onBegin)
    val move by rememberUpdatedState(onMove)
    val end by rememberUpdatedState(onEnd)
    val cancel by rememberUpdatedState(onCancel)
    val shape = RoundedCornerShape(20.dp)
    val ink = Color(0xFF261E37)
    Canvas(modifier.testTag("handwriting-pad").clip(shape)
        .background(Color(0xFFFFFCF4))
        .border(1.dp, Color(0xFFD2C3EC), shape)
        .semantics {
            contentDescription = when {
                live -> "实时手写画布，依次写 1 到 8 位数字"
                sequence -> "手写画布，单行写1到8位数字"
                scattered -> "散布手写画布，写 1 到 8 个彼此分开的数字"
                else -> "手写画布，请用手指书写一个0到9数字"
            }
        }
        .pointerInput(sequence, live, scattered) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                down.consume()
                begin(down.position.x / size.width, down.position.y / size.height)
                var completed = false
                try {
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        event.changes.forEach { it.consume() }
                        if (!change.pressed) { end(); completed = true; break }
                        move(change.position.x / size.width, change.position.y / size.height)
                    }
                } finally { if (!completed) cancel() }
            }
        }) {
        // Display-only paper: InkRenderer still exports white background and ink only.
        val grid = 20.dp.toPx()
        val columns = (size.width / grid).toInt()
        val rows = (size.height / grid).toInt()
        val xInset = (size.width - (columns - 1) * grid) / 2
        val yInset = (size.height - (rows - 1) * grid) / 2
        repeat(rows) { row ->
            repeat(columns) { column ->
                drawCircle(Color(0xFFDDD0E4), .85.dp.toPx(), Offset(xInset + column * grid, yInset + row * grid))
            }
        }
        val width = size.width * InkRenderer.WIDTH_RATIO
        strokes.forEach { points ->
            if (points.size == 1) {
                drawCircle(ink, width / 2, Offset(points[0].x * size.width, points[0].y * size.height))
            } else if (points.isNotEmpty()) {
                val path = Path().apply {
                    moveTo(points[0].x * size.width, points[0].y * size.height)
                    points.drop(1).forEach { lineTo(it.x * size.width, it.y * size.height) }
                }
                drawPath(path, ink, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
    }
}
