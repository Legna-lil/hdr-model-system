package com.example.frontend_android.data

import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

class HdrRepository(val sessions: SessionStore, private val api: ApiClient = ApiClient()) {
    suspend fun availableModels(): List<ActiveModel> = availableModels(sessions.state.value)

    private suspend fun availableModels(snapshot: Session): List<ActiveModel> {
        val values = call(snapshot, Endpoints.MODELS) as JSONArray
        return (0 until values.length()).map { index ->
            val row = values.getJSONObject(index)
            val name = if (row.isNull("name")) "" else row.optString("name")
            ActiveModel(row.getString("id"), name, row.optBoolean("active"))
        }
    }
    suspend fun history(page: Int): HistoryPage {
        val snapshot = sessions.state.value
        val value = call(snapshot, "/api/recognition/records?page=$page&size=20") as JSONObject
        val items = value.getJSONArray("items")
        val history = HistoryPage((0 until items.length()).map { index ->
            val row = items.getJSONObject(index)
            HistoryRecord(row.getLong("id"), row.optString("createdAt"),
                if (row.isNull("predictedDigit")) null else row.getInt("predictedDigit"),
                if (row.isNull("confidence")) null else row.getDouble("confidence"),
                row.getString("modelId"), row.getInt("success") == 1, row.optString("errorCode"), row.getLong("latencyMs"), if (row.isNull("predictedText")) null else row.getString("predictedText"))
        }, value.getInt("page"), value.getLong("total"))
        if (history.items.isEmpty()) return history
        val models = try {
            availableModels(snapshot)
        } catch (e: CancellationException) {
            throw e
        } catch (e: SessionChanged) {
            throw e
        } catch (e: Exception) {
            sessions.checkCurrent(snapshot)
            return history
        }
        return history.withModelNames(models)
    }
    suspend fun clearHistory() { call(sessions.state.value, "/api/recognition/records", "DELETE") }
    private suspend fun call(snapshot: Session, path: String, method: String = "GET", json: JSONObject? = null,
                             pngs: List<ByteArray> = emptyList(), authenticated: Boolean = true,
                             submissionId: String? = null): Any? {
        try {
            val result = api.request(snapshot, path, method, json, pngs, authenticated, submissionId)
            sessions.checkCurrent(snapshot)
            return result
        } catch (e: ApiException) {
            if (authenticated && e.status == 401) sessions.logout(snapshot)
            throw e
        }
    }
    suspend fun login(username: String, password: String) {
        val snapshot = sessions.state.value
        val data = call(snapshot, Endpoints.LOGIN, "POST", JSONObject().put("username", username.trim()).put("password", password), authenticated = false) as JSONObject
        val token = data.getString("token")
        require(token.isNotBlank() && data.getString("tokenType").equals("Bearer", true)) { "登录响应不合法" }
        sessions.login(snapshot, token, user(data.getJSONObject("user")))
    }
    suspend fun register(username: String, password: String, nickname: String) {
        call(sessions.state.value, Endpoints.REGISTER, "POST", JSONObject().put("username", username.trim())
            .put("password", password).put("nickname", nickname.trim()), authenticated = false)
    }
    suspend fun identify() {
        val snapshot = sessions.state.value
        val user = user(call(snapshot, Endpoints.ME) as JSONObject)
        sessions.identify(snapshot, user)
    }
    suspend fun health() {
        val snapshot = sessions.state.value
        val data = api.request(snapshot, Endpoints.HEALTH, authenticated = false) as JSONObject
        if (snapshot.server != sessions.state.value.server) throw SessionChanged()
        require(data.getString("status") == "UP") { "后端尚未就绪" }
    }
    suspend fun changePassword(old: String, new: String) {
        val snapshot = sessions.state.value
        call(snapshot, Endpoints.PASSWORD, "POST", JSONObject().put("oldPassword", old).put("newPassword", new))
        sessions.logout(snapshot)
    }
    suspend fun deactivate(password: String) {
        val snapshot = sessions.state.value
        call(snapshot, Endpoints.DEACTIVATE, "POST", JSONObject().put("password", password))
        sessions.logout(snapshot)
    }
    suspend fun predict(png: ByteArray, sequence: Boolean = false): Prediction {
        if (sequence) {
            return predictSegmented(png, "/api/recognition/predict-sequence")
        }
        val value = call(sessions.state.value, Endpoints.PREDICT, "POST", pngs = listOf(png)) as JSONObject
        return parsePrediction(value)
    }
    suspend fun predictScattered(png: ByteArray): Prediction =
        predictSegmented(png, Endpoints.PREDICT_SCATTERED, includeBoxes = true)

    private suspend fun predictSegmented(png: ByteArray, path: String, includeBoxes: Boolean = false): Prediction {
        val value = call(sessions.state.value, path, "POST", pngs = listOf(png)) as JSONObject
        return parseSequence(value, includeBoxes)
    }

    suspend fun preview(snapshot: Session, png: ByteArray): Prediction {
        val value = call(snapshot, Endpoints.PREVIEW, "POST", pngs = listOf(png)) as JSONObject
        return parsePrediction(value)
    }
    suspend fun predictOrdered(snapshot: Session, pngs: List<ByteArray>, submissionId: String): Prediction {
        val value = call(snapshot, Endpoints.PREDICT_ORDERED, "POST", pngs = pngs, submissionId = submissionId) as JSONObject
        return parseSequence(value).also {
            require(it.digits.size == pngs.size) { "数字串响应位数不匹配" }
        }
    }
    private fun parseSequence(value: JSONObject, includeBoxes: Boolean = false): Prediction {
        val array = value.getJSONArray("digits")
        val digits = (0 until array.length()).map { index ->
            val row = array.getJSONObject(index)
            val prediction = parsePrediction(row)
            if (!includeBoxes) prediction else {
                val coordinates = row.getJSONArray("box")
                require(coordinates.length() == 4) { "检测框坐标不合法" }
                val box = DigitBox(coordinates.getInt(0), coordinates.getInt(1), coordinates.getInt(2), coordinates.getInt(3))
                require(box.left in 0 until box.right && box.top in 0 until box.bottom &&
                    box.right <= 4096 && box.bottom <= 4096) { "检测框坐标不合法" }
                prediction.copy(box = box)
            }
        }
        val text = value.getString("text")
        val model = value.getString("modelId")
        require(text.matches(Regex("[0-9]{1,8}")) && digits.joinToString("") { it.digit.toString() } == text && digits.all { it.modelId == model }) { "数字串响应不合法" }
        return digits.first().copy(text = text, digits = digits, historySaved = value.getBoolean("historySaved"))
    }
    private fun parsePrediction(value: JSONObject): Prediction {
        val array = value.getJSONArray("probabilities")
        val probabilities = (0 until array.length()).map { array.getDouble(it).toFloat() }
        val digit = value.getInt("prediction")
        val confidence = value.getDouble("confidence").toFloat()
        val model = value.getString("modelId")
        require(digit in 0..9 && probabilities.size == 10 && probabilities.all { it.isFinite() && it in 0f..1f }
            && confidence.isFinite() && confidence in 0f..1f && model.isNotBlank()
            && kotlin.math.abs(probabilities.sum() - 1f) < 0.001f
            && kotlin.math.abs(confidence - probabilities[digit]) < 0.001f) { "模型返回的识别数据不完整" }
        return Prediction(digit, confidence, probabilities, model,
            if (value.isNull("historySaved")) null else value.getBoolean("historySaved"))
    }
    private fun user(value: JSONObject): User {
        val user = User(value.getLong("id"), value.getString("username"), value.optString("nickname").takeUnless { it.isBlank() || it == "null" }, value.getString("role"))
        require(user.id > 0 && user.username.isNotBlank()) { "用户响应不合法" }
        return user
    }
}
