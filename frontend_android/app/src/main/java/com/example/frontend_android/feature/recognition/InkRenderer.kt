package com.example.frontend_android.feature.recognition

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import java.io.ByteArrayOutputStream

object InkRenderer {
    const val IMAGE_SIZE = 320
    const val WIDTH_RATIO = 0.045f

    internal fun digitPng(digit: DigitInk): ByteArray {
        val bounds = digit.bounds
        val span = maxOf(bounds.right - bounds.left, bounds.bottom - bounds.top)
        val scale = .9f / maxOf(span, .9f)
        val centerX = (bounds.left + bounds.right) / 2
        val centerY = (bounds.top + bounds.bottom) / 2
        return png(digit.strokes.map { stroke ->
            stroke.map { point -> InkPoint(.5f + (point.x - centerX) * scale, .5f + (point.y - centerY) * scale) }
        })
    }

    fun png(strokes: List<List<InkPoint>>, size: Int = IMAGE_SIZE, width: Int = size): ByteArray {
        require(strokes.isNotEmpty()) { "请先手写一个数字" }
        val bitmap = Bitmap.createBitmap(width, size, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.WHITE)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                strokeWidth = size * WIDTH_RATIO
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
            strokes.forEach { points ->
                if (points.size == 1) {
                    paint.style = Paint.Style.FILL
                    canvas.drawCircle(points[0].x * width, points[0].y * size, paint.strokeWidth / 2, paint)
                } else if (points.isNotEmpty()) {
                    paint.style = Paint.Style.STROKE
                    val path = Path().apply {
                        moveTo(points[0].x * width, points[0].y * size)
                        points.drop(1).forEach { lineTo(it.x * width, it.y * size) }
                    }
                    canvas.drawPath(path, paint)
                }
            }
            return ByteArrayOutputStream().use { output ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
                output.toByteArray()
            }
        } finally { bitmap.recycle() }
    }
}
