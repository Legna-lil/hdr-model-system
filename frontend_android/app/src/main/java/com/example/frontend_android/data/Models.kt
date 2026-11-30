package com.example.frontend_android.data

data class User(val id: Long, val username: String, val nickname: String?, val role: String)
data class Prediction(val digit: Int, val confidence: Float, val probabilities: List<Float>, val modelId: String, val historySaved: Boolean? = null, val text: String? = null, val digits: List<Prediction> = emptyList(), val box: DigitBox? = null)
data class DigitBox(val left: Int, val top: Int, val right: Int, val bottom: Int)
data class ActiveModel(val id: String, val name: String, val active: Boolean = false) {
    val displayName: String get() = name.ifBlank { id }
}
data class HistoryRecord(val id: Long, val createdAt: String, val digit: Int?, val confidence: Double?,
                         val modelId: String, val success: Boolean, val errorCode: String, val latencyMs: Long,
                         val text: String? = null, val modelName: String? = null) {
    val displayedModelName: String get() = modelName ?: modelId
}
data class HistoryPage(val items: List<HistoryRecord> = emptyList(), val page: Int = 1, val total: Long = 0) {
    fun withModelNames(models: List<ActiveModel>): HistoryPage {
        val names = models.associate { it.id to it.displayName }
        return copy(items = items.map { it.copy(modelName = names[it.modelId]) })
    }
}
data class Session(val server: String = "http://10.0.2.2:8080", val token: String? = null,
                   val user: User? = null, val revision: Long = 0)
class ApiException(val status: Int, message: String) : Exception(message)
class SessionChanged : Exception("账号或服务已更改，请重试")

object Endpoints {
    const val HEALTH = "/api/health"
    const val LOGIN = "/api/auth/login"
    const val REGISTER = "/api/auth/register"
    const val ME = "/api/auth/me"
    const val PASSWORD = "/api/auth/password"
    const val DEACTIVATE = "/api/auth/deactivate"
    const val MODELS = "/api/models"
    const val PREDICT = "/api/recognition/predict"
    const val PREVIEW = "/api/recognition/preview"
    const val PREDICT_ORDERED = "/api/recognition/predict-ordered"
    const val PREDICT_SCATTERED = "/api/recognition/predict-scattered"
}
