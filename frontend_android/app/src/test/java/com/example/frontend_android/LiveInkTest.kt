package com.example.frontend_android

import com.example.frontend_android.feature.recognition.InkPoint
import com.example.frontend_android.feature.recognition.LiveInk
import org.junit.Assert.*
import org.junit.Test

class LiveInkTest {
    @Test fun nearbyQuickStrokeUpdatesTheLastDigit() {
        val ink = LiveInk()
        ink.stroke(.2f, .2f, .4f, .4f, at = 0)
        assertTrue(ink.begin(InkPoint(.35f, .42f), at = 300))
        assertSame(ink.digits.single(), ink.editing)
        ink.end(at = 450)

        assertEquals(listOf(2), ink.digits.map { it.strokes.size })
    }

    @Test fun farStrokeAndStrokeAfterPauseKeepTemporalOrder() {
        val ink = LiveInk()
        ink.stroke(.8f, .2f, .8f, .6f, at = 0)
        ink.stroke(.2f, .2f, .2f, .6f, at = 200)
        ink.stroke(.2f, .2f, .2f, .6f, at = 1_000)

        assertEquals(listOf(.8f, .2f, .2f), ink.digits.map { it.strokes.single().first().x })
    }

    @Test fun undoKeepsOtherDigitsAndCancelKeepsCompletedStrokes() {
        val ink = LiveInk()
        ink.stroke(.8f, .2f, .8f, .6f, at = 0)
        val first = ink.digits.single()
        ink.stroke(.2f, .2f, .2f, .6f, at = 200)
        ink.stroke(.26f, .4f, .15f, .4f, at = 400)

        ink.undo()
        assertSame(first, ink.digits.first())
        assertEquals(listOf(1, 1), ink.digits.map { it.strokes.size })
        assertTrue(ink.begin(InkPoint(.2f, .4f), at = 500))
        ink.cancel()
        assertEquals(2, ink.strokes.size)
        ink.undo()
        assertEquals(listOf(first), ink.digits)
    }

    @Test fun eighthDigitAcceptsNearbyCorrectionsButRejectsANinthDigit() {
        val ink = LiveInk()
        repeat(8) { index -> ink.stroke(.2f, .2f, .2f, .6f, at = index * 1_000L) }
        assertFalse(ink.begin(InkPoint(.8f, .2f), at = 7_200))
        assertTrue(ink.begin(InkPoint(.2f, .2f), at = 7_350))
        ink.end(at = 7_450)

        assertEquals(8, ink.digits.size)
        assertEquals(2, ink.digits.last().strokes.size)
    }

    private fun LiveInk.stroke(x1: Float, y1: Float, x2: Float, y2: Float, at: Long) {
        assertTrue(begin(InkPoint(x1, y1), at))
        move(InkPoint(x2, y2))
        end(at + 100)
    }
}
