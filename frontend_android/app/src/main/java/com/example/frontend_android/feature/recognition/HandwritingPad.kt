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
import androidx.compose.ui.graphics.PathEffect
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
                   modifier: Modifier = Modifier) {
    val begin by rememberUpdatedState(onBegin)
    val move by rememberUpdatedState(onMove)
    val end by rememberUpdatedState(onEnd)
    val cancel by rememberUpdatedState(onCancel)
    Canvas(modifier.testTag("handwriting-pad").clip(RoundedCornerShape(16.dp))
        .background(Color(0xFFFFFEF5))
        .border(1.dp, Color(0xFFE0E2D8), RoundedCornerShape(16.dp))
        .semantics { contentDescription = "手写画布，请用手指书写一个0到9数字" }
        .pointerInput(Unit) {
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
        repeat(9) { index ->
            drawRoundRect(Color(0xFFD8DAD0),
                topLeft = Offset(size.width * (index + 1) / 10 - 4.dp.toPx(), 8.dp.toPx()),
                size = androidx.compose.ui.geometry.Size(8.dp.toPx(), 7.dp.toPx()),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.dp.toPx()))
        }
        repeat(7) { index ->
            val y = size.height * (.19f + index * .11f)
            drawLine(Color(0xFFDCDDD3), Offset(10.dp.toPx(), y), Offset(size.width - 10.dp.toPx(), y),
                strokeWidth = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 4.dp.toPx())))
        }
        val width = size.width * InkRenderer.WIDTH_RATIO
        strokes.forEach { points ->
            if (points.size == 1) {
                drawCircle(Color.Black, width / 2, Offset(points[0].x * size.width, points[0].y * size.height))
            } else if (points.isNotEmpty()) {
                val path = Path().apply {
                    moveTo(points[0].x * size.width, points[0].y * size.height)
                    points.drop(1).forEach { lineTo(it.x * size.width, it.y * size.height) }
                }
                drawPath(path, Color.Black, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
    }
}
