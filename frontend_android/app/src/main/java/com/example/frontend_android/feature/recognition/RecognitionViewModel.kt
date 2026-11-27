package com.example.frontend_android.feature.recognition

import androidx.lifecycle.ViewModel
import android.content.ContentResolver
import android.net.Uri
import android.os.SystemClock
import androidx.lifecycle.viewModelScope
import com.example.frontend_android.data.ActiveModel
import com.example.frontend_android.data.HdrRepository
import com.example.frontend_android.data.Prediction
import com.example.frontend_android.data.Session
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.coroutines.coroutineContext

enum class RecognitionMode { SINGLE, SEQUENCE, LIVE }

data class RecognitionState(val strokes: List<List<InkPoint>> = emptyList(), val drawing: Boolean = false,
                            val uploadedImage: ByteArray? = null, val mode: RecognitionMode = RecognitionMode.SINGLE,
                            val busy: Boolean = false, val result: Prediction? = null, val error: String? = null,
                            val model: ActiveModel? = null, val modelMessage: String = "登录后查询当前模型",
                            val choices: List<ActiveModel> = emptyList(),
                            val liveDigits: List<Int?> = emptyList(), val livePreviewFailed: Boolean = false) {
    val sequence: Boolean get() = mode == RecognitionMode.SEQUENCE
    val live: Boolean get() = mode == RecognitionMode.LIVE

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
    private val liveInk = LiveInk()
    private val previews = mutableMapOf<DigitInk, Prediction?>()
    private val previewJobs = mutableMapOf<DigitInk, Job>()
    private var settle: Job? = null
    private var liveRevision = 0L
    private var submissionId: String? = null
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
                    resetLiveInk()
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
    fun mode(mode: RecognitionMode) {
        if (mutable.value.busy || mutable.value.drawing || mutable.value.mode == mode) return
        clear()
        mutable.update { it.copy(mode = mode) }
    }
    fun begin(x: Float, y: Float) {
        if (!mutable.value.live) {
            edit({ begin(x, y) }, true)
            return
        }
        if (mutable.value.busy) return
        if (!liveInk.begin(InkPoint(x, y), SystemClock.elapsedRealtime())) {
            mutable.update { it.copy(error = "最多可写 8 位数字，可以撤销或完成识别") }
            return
        }
        settle?.cancel()
        val editing = liveInk.editing
        if (editing == null) liveInk.digits.lastOrNull()?.let(::preview)
        else {
            previewJobs.remove(editing)?.cancel()
            previews.remove(editing)
        }
        mutable.update { it.copy(error = null) }
        publishLiveInk()
    }
    fun move(x: Float, y: Float) {
        if (!mutable.value.live) edit({ move(x, y) }, true)
        else if (liveInk.drawing) {
            liveInk.move(InkPoint(x, y))
            mutable.update { it.copy(strokes = liveInk.strokes) }
        }
    }
    fun end() {
        if (!mutable.value.live) {
            ink.end()
            mutable.update { it.copy(drawing = false) }
            return
        }
        val digit = liveInk.end(SystemClock.elapsedRealtime()) ?: return
        captureChanged()
        publishLiveInk()
        schedulePreview(digit)
    }
    fun cancelStroke() {
        if (!mutable.value.live) edit({ cancelStroke() }, false)
        else if (liveInk.drawing) {
            val editing = liveInk.editing
            liveInk.cancel()
            publishLiveInk()
            editing?.let(::schedulePreview)
        }
    }
    fun undo() {
        if (!mutable.value.live) {
            edit({ undo() }, false)
            return
        }
        if (mutable.value.busy || liveInk.drawing) return
        val last = liveInk.digits.lastOrNull() ?: return
        settle?.cancel()
        previewJobs.remove(last)?.cancel()
        previews.remove(last)
        liveInk.undo()
        captureChanged()
        publishLiveInk()
        liveInk.digits.lastOrNull()?.let(::schedulePreview)
    }
    fun clear() {
        resetLiveInk()
        edit({ clear() }, false)
        mutable.update { it.copy(liveDigits = emptyList(), livePreviewFailed = false) }
    }

    private fun captureChanged() {
        liveRevision++
        submissionId = null
        mutable.update { it.copy(result = null, error = null) }
    }

    private fun resetLiveInk() {
        liveRevision++
        submissionId = null
        liveInk.clear()
        settle?.cancel()
        stopPreviewRequests()
        previews.clear()
    }

    private fun stopPreviewRequests() {
        val running = previewJobs.values.toList()
        previewJobs.clear()
        running.forEach { it.cancel() }
    }

    private fun publishLiveInk() {
        val digits = liveInk.digits
        val editing = liveInk.editing
        val predictions = digits.map { if (it === editing) null else previews[it]?.digit }
        mutable.update {
            it.copy(strokes = liveInk.strokes, drawing = liveInk.drawing,
                liveDigits = if (liveInk.drawing && editing == null) predictions + listOf(null) else predictions,
                livePreviewFailed = digits.any { digit -> digit !== editing && previews.containsKey(digit) && previews[digit] == null })
        }
    }

    private fun schedulePreview(digit: DigitInk) {
        settle?.cancel()
        settle = viewModelScope.launch {
            delay((digit.endedAt + LiveInk.PAUSE_MS - SystemClock.elapsedRealtime()).coerceAtLeast(0))
            preview(digit)
        }
    }

    private fun preview(digit: DigitInk) {
        if (digit in previews || digit in previewJobs) return
        val session = repository.sessions.state.value
        if (session.user == null) return
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            try {
                val png = withContext(Dispatchers.Default) { InkRenderer.digitPng(digit) }
                val prediction = repository.preview(session, png)
                if (previewJobs[digit] === coroutineContext[Job] && canApplyPreview(digit, session)) {
                    previews[digit] = prediction
                    publishLiveInk()
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                if (previewJobs[digit] === coroutineContext[Job] && canApplyPreview(digit, session)) {
                    previews[digit] = null
                    publishLiveInk()
                }
            } finally {
                if (previewJobs[digit] === coroutineContext[Job]) previewJobs.remove(digit)
            }
        }
        previewJobs[digit] = job
        job.start()
    }

    private fun isCurrentSession(session: Session): Boolean = repository.sessions.state.value.let {
        it.revision == session.revision && it.server == session.server
    }

    private fun canApplyPreview(digit: DigitInk, session: Session): Boolean =
        isCurrentSession(session) && mutable.value.live && digit in liveInk.digits && liveInk.editing !== digit

    fun selectImage(resolver: ContentResolver, uri: Uri) {
        if (mutable.value.live) return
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
        if (mutable.value.live) {
            recognizeLive()
            return
        }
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

    private fun recognizeLive() {
        val digits = liveInk.digits
        val session = repository.sessions.state.value
        if (session.user == null || digits.isEmpty() || mutable.value.result?.historySaved == true) return
        val revision = liveRevision
        val id = submissionId ?: UUID.randomUUID().toString().also { submissionId = it }
        fun isCurrent() = isCurrentSession(session) && liveRevision == revision && mutable.value.live
        mutable.update { it.copy(busy = true, error = null) }
        request = viewModelScope.launch {
            try {
                val images = withContext(Dispatchers.Default) { digits.map(InkRenderer::digitPng) }
                val result = repository.predictOrdered(session, images, id)
                if (isCurrent()) mutable.update { it.copy(result = result) }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (isCurrent()) mutable.update { it.copy(error = e.message ?: "识别失败，请重试") }
            } finally { if (isCurrent()) mutable.update { it.copy(busy = false) } }
        }
    }
}
