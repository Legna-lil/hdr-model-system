package com.example.frontend_android.feature.recognition

import kotlin.math.hypot

internal class LiveInk {
    companion object {
        const val PAUSE_MS = 650L
        private const val NEARBY = .07f
        private const val MAX_DIGITS = 8
    }

    private val completed = mutableListOf<DigitInk>()
    private var active: MutableList<InkPoint>? = null
    val digits: List<DigitInk> get() = completed.toList()
    val strokes: List<List<InkPoint>>
        get() = completed.flatMap { it.strokes } + listOfNotNull(active?.toList())
    val drawing: Boolean get() = active != null
    var editing: DigitInk? = null
        private set

    fun begin(point: InkPoint, at: Long): Boolean {
        if (drawing) return false
        val start = point.clamped()
        val recent = completed.lastOrNull()?.takeIf {
            at - it.endedAt in 0 until PAUSE_MS && it.bounds.distanceTo(start) <= NEARBY
        }
        if (recent == null && completed.size == MAX_DIGITS) return false
        editing = recent
        active = mutableListOf(start)
        return true
    }

    fun move(point: InkPoint) {
        active?.add(point.clamped())
    }

    fun end(at: Long): DigitInk? {
        val stroke = active ?: return null
        val previous = editing?.lines.orEmpty()
        if (editing != null) completed.removeAt(completed.lastIndex)
        val digit = DigitInk(previous + TimedInk(stroke.toList(), at))
        completed.add(digit)
        cancel()
        return digit
    }

    fun cancel() {
        active = null
        editing = null
    }

    fun undo() {
        if (drawing || completed.isEmpty()) return
        val last = completed.removeAt(completed.lastIndex)
        if (last.lines.size > 1) completed.add(DigitInk(last.lines.dropLast(1)))
    }

    fun clear() {
        cancel()
        completed.clear()
    }

    private fun InkPoint.clamped() = InkPoint(x.coerceIn(0f, 1f), y.coerceIn(0f, 1f))
}

internal data class TimedInk(val points: List<InkPoint>, val endedAt: Long)

// A new instance represents changed ink at a position, even if its position is unchanged.
internal class DigitInk(val lines: List<TimedInk>) {
    val strokes = lines.map { it.points }
    val endedAt = lines.last().endedAt
    val bounds = strokes.flatten().let { points ->
        InkBounds(points.minOf { it.x }, points.minOf { it.y }, points.maxOf { it.x }, points.maxOf { it.y })
    }
}

internal data class InkBounds(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    fun distanceTo(point: InkPoint): Float {
        val dx = maxOf(left - point.x, point.x - right, 0f)
        val dy = maxOf(top - point.y, point.y - bottom, 0f)
        return hypot(dx, dy)
    }
}
