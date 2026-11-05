package com.example.frontend_android

import android.content.Context
import android.graphics.BitmapFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.frontend_android.data.*
import com.example.frontend_android.feature.recognition.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.net.ServerSocket
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Device-only tests: isolated preference namespace and loopback HTTP fixture, no real accounts. */
@RunWith(AndroidJUnit4::class)
class ClientInstrumentedTest {
    private fun context(): Context = InstrumentationRegistry.getInstrumentation().context

    @Test fun encryptedSessionRestoresTokenButNotCachedIdentityAndRejectsOldResponses() {
        val context = context()
        context.getSharedPreferences("hdr_session", Context.MODE_PRIVATE).edit().clear().commit()
        val store = SessionStore(context)
        val user = User(1, "fixture", null, "USER")
        store.login(store.state.value, "fixture-token-never-a-real-credential", user)
        val disk = context.getSharedPreferences("hdr_session", Context.MODE_PRIVATE).getString("token", "")!!
        assertFalse(disk.contains("fixture-token"))
        val restored = SessionStore(context)
        assertEquals("fixture-token-never-a-real-credential", restored.state.value.token)
        assertNull(restored.state.value.user)
        val old = store.state.value
        store.logout()
        assertTrue(runCatching { store.identify(old, user) }.exceptionOrNull() is SessionChanged)
        assertTrue(runCatching { store.login(old, "late-token", user) }.exceptionOrNull() is SessionChanged)
        assertNull(store.state.value.token)
        store.login(store.state.value, "new-session-token", user)
        store.logout(old)
        assertEquals("new-session-token", store.state.value.token)
        store.server("http://192.168.1.2:8080")
        assertNull(store.state.value.user)
        context.getSharedPreferences("hdr_session", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test fun pngContainsWhiteBackgroundAndBlackStroke() {
        val data = InkRenderer.png(listOf(listOf(InkPoint(0.5f, 0.2f), InkPoint(0.5f, 0.8f))))
        val image = BitmapFactory.decodeByteArray(data, 0, data.size)
        try {
            assertEquals(320, image.width)
            assertEquals(android.graphics.Color.WHITE, image.getPixel(10, 10))
            assertEquals(android.graphics.Color.BLACK, image.getPixel(160, 160))
        } finally { image.recycle() }
    }

    @Test fun multipartPredictionUsesBearerAnd401ClearsCurrentSession() = runBlocking<Unit> {
        val context = context()
        context.getSharedPreferences("hdr_session", Context.MODE_PRIVATE).edit().clear().commit()
        ServerSocket(0).use { server ->
            val executor = Executors.newSingleThreadExecutor()
            try {
                val received = executor.submit<String> {
                    server.accept().use { socket ->
                        socket.soTimeout = 5000
                        val input = socket.getInputStream()
                        val headers = StringBuilder()
                        while (!headers.endsWith("\r\n\r\n")) headers.append(input.read().also { check(it >= 0) }.toChar())
                        val length = Regex("Content-Length: (\\d+)", RegexOption.IGNORE_CASE).find(headers)?.groupValues?.get(1)?.toInt() ?: 0
                        val body = ByteArray(length)
                        var offset = 0
                        while (offset < length) {
                            val count = input.read(body, offset, length - offset)
                            check(count > 0)
                            offset += count
                        }
                        check(String(body, Charsets.ISO_8859_1).contains("name=\"file\"; filename=\"digit.png\""))
                        val json = "{\"code\":401,\"message\":\"会话已失效\",\"data\":null}"
                        socket.getOutputStream().write(("HTTP/1.1 401 Unauthorized\r\nContent-Type: application/json\r\nContent-Length: ${json.toByteArray().size}\r\nConnection: close\r\n\r\n$json").toByteArray())
                        headers.toString()
                    }
                }
                val store = SessionStore(context)
                store.server("http://127.0.0.1:${server.localPort}")
                store.login(store.state.value, "fixture-token", User(1, "fixture", null, "USER"))
                val failure = runCatching { HdrRepository(store).predict(InkRenderer.png(listOf(listOf(InkPoint(0.5f, 0.5f))))) }.exceptionOrNull()
                assertTrue(failure is ApiException && failure.status == 401)
                assertNull(store.state.value.token)
                val headers = received.get(5, TimeUnit.SECONDS)
                assertTrue(headers.startsWith("POST /api/recognition/predict "))
                assertTrue(headers.contains("Authorization: Bearer fixture-token", ignoreCase = true))
                assertTrue(headers.contains("multipart/form-data; boundary="))
            } finally { executor.shutdownNow() }
        }
        context.getSharedPreferences("hdr_session", Context.MODE_PRIVATE).edit().clear().commit()
    }
}
