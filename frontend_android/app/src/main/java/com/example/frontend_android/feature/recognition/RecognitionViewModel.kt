package com.example.frontend_android.feature.recognition

import androidx.lifecycle.ViewModel
import android.content.ContentResolver
import android.net.Uri
import androidx.lifecycle.viewModelScope
import com.example.frontend_android.data.ActiveModel
import com.example.frontend_android.data.HdrRepository
import com.example.frontend_android.data.Prediction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class RecognitionState(val strokes: List<List<InkPoint>> = emptyList(), val drawing: Boolean = false,
                            val uploadedImage: ByteArray? = null, val sequence: Boolean = false,
                            val busy: Boolean = false, val result: Prediction? = null, val error: String? = null,
                            val model: ActiveModel? = null, val modelMessage: String = "登录后查询当前模型",
                            val choices: List<ActiveModel> = emptyList()) {
    val displayedModelName: String
        get() {
            val prediction = result ?: return model?.displayName ?: "未获取 · 点此重试"
            return choices.firstOrNull { it.id == prediction.modelId }?.displayName
                ?: model?.takeIf { it.id == prediction.modelId }?.displayName
                ?: prediction.modelId
        }
}

class RecognitionViewModel(private val repository: HdrRepository) : ViewModel() {
    private val ink = Drawing()
    private val mutable = MutableStateFlow(RecognitionState())
    val state = mutable.asStateFlow()
    private var request: Job? = null
    private var modelRequest: Job? = null
    init {
        viewModelScope.launch {
            var previous = -1L
            repository.sessions.state.collectLatest { session ->
                if (previous != session.revision) {
                    previous = session.revision
                    request?.cancel()
                    modelRequest?.cancel()
                    ink.clear()
                    mutable.value = RecognitionState()
                }
                if (session.user != null) refreshModel()
            }
        }
    }
    private fun edit(action: Drawing.() -> Unit, drawing: Boolean) {
        request?.cancel()
        ink.action()
        mutable.update { it.copy(strokes = ink.strokes, drawing = drawing, uploadedImage = null, result = null, error = null, busy = false) }
    }
    fun mode(sequence: Boolean) { clear(); mutable.update { it.copy(sequence = sequence) } }
    fun begin(x: Float, y: Float) = edit({ begin(x, y) }, true)
    fun move(x: Float, y: Float) = edit({ move(x, y) }, true)
    fun end() { ink.end(); mutable.update { it.copy(drawing = false) } }
    fun cancelStroke() = edit({ cancelStroke() }, false)
    fun undo() = edit({ undo() }, false)
    fun clear() = edit({ clear() }, false)
    fun selectImage(resolver: ContentResolver, uri: Uri) {
        clear()
        val revision = ink.revision
        mutable.update { it.copy(busy = true) }
        request = viewModelScope.launch {
            try {
                val png = withContext(Dispatchers.IO) { ImageInput.png(resolver, uri) }
                if (ink.revision == revision) mutable.update { it.copy(uploadedImage = png) }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (ink.revision == revision) mutable.update { it.copy(error = e.message ?: "读取图片失败") }
            } finally { if (ink.revision == revision) mutable.update { it.copy(busy = false) } }
        }
    }
    fun refreshModel() {
        modelRequest?.cancel()
        mutable.update { it.copy(modelMessage = "正在查询当前模型…") }
        modelRequest = viewModelScope.launch {
            try {
                val choices = repository.availableModels()
                val model = choices.firstOrNull { it.active }
                mutable.update { it.copy(model = model, choices = choices, modelMessage = model?.displayName ?: "没有活跃模型") }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { mutable.update { it.copy(model = null, modelMessage = e.message ?: "模型信息暂不可用") } }
        }
    }
    fun selectModel(id: String) {
        clear()
        modelRequest?.cancel()
        mutable.update { it.copy(busy = true) }
        request = viewModelScope.launch {
            try {
                repository.selectModel(id)
                refreshModel()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { mutable.update { it.copy(error = e.message ?: "切换失败，保留原模型") } }
            finally { mutable.update { it.copy(busy = false) } }
        }
    }
    fun recognize() {
        if (mutable.value.busy || mutable.value.drawing) return
        val uploaded = mutable.value.uploadedImage
        if (ink.isEmpty && uploaded == null) { mutable.update { it.copy(error = "请先手写或上传一个0–9数字") }; return }
        val revision = ink.revision
        val strokes = ink.strokes
        val sequence = mutable.value.sequence
        mutable.update { it.copy(busy = true, result = null, error = null) }
        request = viewModelScope.launch {
            try {
                val png = uploaded ?: withContext(Dispatchers.Default) { InkRenderer.png(strokes, width = if (sequence) 960 else 320) }
                val result = repository.predict(png, sequence)
                if (ink.revision == revision) mutable.update { it.copy(result = result) }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (ink.revision == revision) mutable.update { it.copy(error = e.message ?: "识别失败，请重试") }
            } finally { if (ink.revision == revision) mutable.update { it.copy(busy = false) } }
        }
    }
}
