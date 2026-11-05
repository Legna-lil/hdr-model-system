package com.example.frontend_android

import com.example.frontend_android.core.ClientRules
import com.example.frontend_android.feature.recognition.Drawing
import org.junit.Assert.*
import org.junit.Test

class ClientRulesTest {
    @Test fun accountCancellationRequiresCurrentPasswordAndTypedConfirmation() {
        assertNotNull(ClientRules.cancellation("", "注销"))
        assertNotNull(ClientRules.cancellation(" ".repeat(6), "注销"))
        assertNotNull(ClientRules.cancellation("中".repeat(25), "注销"))
        assertNotNull(ClientRules.cancellation("fixture", "退出"))
        assertNull(ClientRules.cancellation(" fixture ", "注销"))
    }

    @Test fun credentialsFollowBackendRulesWithoutTrimmingPasswords() {
        assertNull(ClientRules.registration("user_01", " 1234 ", "昵称", " 1234 "))
        assertNotNull(ClientRules.registration("a", "abcdef", "", "abcdef"))
        assertNotNull(ClientRules.password(" ".repeat(6)))
        assertNotNull(ClientRules.password("中".repeat(25)))
        assertNotNull(ClientRules.changePassword("abcdef", "abcdef", "abcdef"))
        assertNotNull(ClientRules.changePassword("oldpass", "newpass", "otherpass"))
        assertNull(ClientRules.changePassword("oldpass", "newpass", "newpass"))
    }

    @Test fun serviceUrlAcceptsOriginsOnly() {
        assertEquals("http://10.0.2.2:8080", ClientRules.server(" http://10.0.2.2:8080/ "))
        assertEquals("https://example.org", ClientRules.server("https://example.org"))
        for (bad in listOf("file:///tmp", "http://user:pass@host", "http://host/api", "http://host?x=1", "http://host/#a", "http://host:99999", "http://")) {
            assertTrue(bad, runCatching { ClientRules.server(bad) }.isFailure)
        }
    }

    @Test fun undoRemovesWholeStrokeAndRevisionInvalidatesOldResults() {
        val drawing = Drawing()
        assertTrue(drawing.isEmpty)
        drawing.begin(0.2f, 0.3f)
        drawing.move(0.4f, 0.5f)
        drawing.end()
        val submittedRevision = drawing.revision
        drawing.begin(0.8f, 0.9f)
        drawing.end()
        drawing.undo()
        assertEquals(1, drawing.strokes.size)
        assertEquals(2, drawing.strokes.first().size)
        assertNotEquals(submittedRevision, drawing.revision)
        drawing.clear()
        assertTrue(drawing.isEmpty)
    }

    @Test fun cancelledGestureDoesNotLeaveAnUnfinishedStroke() {
        val drawing = Drawing()
        drawing.begin(0.3f, 0.3f)
        drawing.cancelStroke()
        assertTrue(drawing.isEmpty)
        drawing.undo()
        assertTrue(drawing.isEmpty)
    }
}
