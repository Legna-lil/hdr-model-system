package com.example.frontend_android.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URI
import java.util.UUID

/** A small transport boundary; replace it without changing screens or feature state. */
class ApiClient {
    suspend fun request(session: Session, path: String, method: String = "GET", json: JSONObject? = null,
                        pngs: List<ByteArray> = emptyList(), authenticated: Boolean = true,
                        submissionId: String? = null): Any? = withContext(Dispatchers.IO) {
        val connection = URI(session.server + path).toURL().openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = 5_000
            connection.readTimeout = 20_000
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("Accept", "application/json")
            if (authenticated) {
                val token = session.token ?: throw ApiException(401, "请先登录")
                connection.setRequestProperty("Authorization", "Bearer $token")
            }
            if (pngs.isNotEmpty()) {
                connection.setRequestProperty("X-Client-Type", "ANDROID")
                val boundary = "hdr-${UUID.randomUUID()}"
                val field = if (path == Endpoints.PREDICT_ORDERED) "files" else "file"
                connection.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
                connection.doOutput = true
                connection.outputStream.use { output ->
                    submissionId?.let {
                        output.write("--$boundary\r\nContent-Disposition: form-data; name=\"submissionId\"\r\n\r\n$it\r\n".toByteArray())
                    }
                    pngs.forEach { png ->
                        output.write("--$boundary\r\nContent-Disposition: form-data; name=\"$field\"; filename=\"digit.png\"\r\nContent-Type: image/png\r\n\r\n".toByteArray())
                        output.write(png)
                        output.write("\r\n".toByteArray())
                    }
                    output.write("--$boundary--\r\n".toByteArray())
                }
            } else if (json != null) {
                val body = json.toString().toByteArray(Charsets.UTF_8)
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.doOutput = true
                connection.outputStream.use { it.write(body) }
            }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val bytes = stream?.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (output.size() <= 2 * 1024 * 1024) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                }
                output.toByteArray()
            } ?: byteArrayOf()
            ensureActive()
            if (bytes.size > 2 * 1024 * 1024) throw ApiException(502, "服务响应过大")
            val response = runCatching { JSONObject(String(bytes, Charsets.UTF_8)) }.getOrNull()
            if (status !in 200..299 || response?.optInt("code") != 200) {
                throw ApiException(status, response?.optString("message")?.takeIf { it.isNotBlank() }
                    ?: "服务请求失败（HTTP $status），请检查Spring Boot服务")
            }
            response.opt("data").takeUnless { it == JSONObject.NULL }
        } catch (e: SocketTimeoutException) {
            throw IOException("连接超时，请检查服务地址、同一网络及防火墙", e)
        } catch (e: IOException) {
            throw IOException("无法连接服务，请检查地址、网络及Spring Boot是否启动", e)
        } finally { connection.disconnect() }
    }
}
