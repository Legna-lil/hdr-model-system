package com.example.frontend_android.feature.recognition

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt

object ImageInput {
    fun png(resolver: ContentResolver, uri: Uri, square: Boolean = true): ByteArray {
        val bytes = resolver.openInputStream(uri)?.use { input ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                require(output.size() + count <= 10 * 1024 * 1024) { "图片不能超过10 MB" }
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        } ?: error("无法读取所选图片")
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        require(bounds.outMimeType in listOf("image/png", "image/jpeg") && bounds.outWidth in 1..4096 && bounds.outHeight in 1..4096) {
            "请选择宽高不超过4096像素的 PNG/JPEG 图片"
        }
        val options = BitmapFactory.Options().apply {
            while (maxOf(bounds.outWidth, bounds.outHeight) / (inSampleSize.coerceAtLeast(1) * 2) >= 320)
                inSampleSize = inSampleSize.coerceAtLeast(1) * 2
        }
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: error("图片损坏，无法解码")
        val orientation = runCatching { bytes.inputStream().use {
            ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        } }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        val matrix = Matrix().apply {
            when (orientation) {
                2 -> setScale(-1f, 1f)
                3 -> setRotate(180f)
                4 -> setScale(1f, -1f)
                5 -> { setRotate(90f); postScale(-1f, 1f) }
                6 -> setRotate(90f)
                7 -> { setRotate(-90f); postScale(-1f, 1f) }
                8 -> setRotate(-90f)
            }
        }
        val source = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        if (source !== decoded) decoded.recycle()
        val side = InkRenderer.IMAGE_SIZE
        val scale = side.toFloat() / maxOf(source.width, source.height)
        val width = source.width * scale
        val height = source.height * scale
        val target = if (square) Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        else Bitmap.createBitmap(width.roundToInt().coerceAtLeast(1), height.roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(target)
            canvas.drawColor(Color.WHITE)
            val bounds = if (square) RectF((side - width) / 2, (side - height) / 2,
                (side + width) / 2, (side + height) / 2)
            else RectF(0f, 0f, target.width.toFloat(), target.height.toFloat())
            canvas.drawBitmap(source, null, bounds, Paint(Paint.FILTER_BITMAP_FLAG))
            return ByteArrayOutputStream().use { output ->
                check(target.compress(Bitmap.CompressFormat.PNG, 100, output))
                output.toByteArray()
            }
        } finally { source.recycle(); target.recycle() }
    }
}
