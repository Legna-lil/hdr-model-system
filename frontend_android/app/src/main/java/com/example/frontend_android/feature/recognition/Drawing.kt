package com.example.frontend_android.feature.recognition

data class InkPoint(val x: Float, val y: Float)

/** Normalized coordinates survive canvas resizing; one list is one complete gesture. */
class Drawing {
    private val lines = mutableListOf<MutableList<InkPoint>>()
    private var drawing = false
    val strokes: List<List<InkPoint>> get() = lines.map { it.toList() }
    val isEmpty: Boolean get() = lines.isEmpty()
    var revision = 0L
        private set

    fun begin(x: Float, y: Float) {
        if (drawing) cancelStroke()
        lines.add(mutableListOf(point(x, y)))
        drawing = true
        revision++
    }
    fun move(x: Float, y: Float) {
        if (!drawing) return
        lines.last().add(point(x, y))
        revision++
    }
    fun end() { drawing = false }
    fun cancelStroke() {
        if (drawing) { lines.removeAt(lines.lastIndex); revision++ }
        drawing = false
    }
    fun undo() {
        if (lines.isNotEmpty()) { lines.removeAt(lines.lastIndex); revision++ }
        drawing = false
    }
    fun clear() {
        lines.clear()
        drawing = false
        revision++
    }
    private fun point(x: Float, y: Float) = InkPoint(x.coerceIn(0f, 1f), y.coerceIn(0f, 1f))
}
