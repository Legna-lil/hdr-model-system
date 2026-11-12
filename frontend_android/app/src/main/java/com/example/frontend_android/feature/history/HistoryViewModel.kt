package com.example.frontend_android.feature.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.frontend_android.data.HdrRepository
import com.example.frontend_android.data.HistoryPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

data class HistoryState(val data: HistoryPage = HistoryPage(), val busy: Boolean = false,
                        val error: String? = null, val message: String? = null)

class HistoryViewModel(private val repository: HdrRepository) : ViewModel() {
    private val mutable = MutableStateFlow(HistoryState())
    val state = mutable.asStateFlow()
    private var job: Job? = null
    private var generation = 0L
    init {
        viewModelScope.launch {
            repository.sessions.state.collectLatest {
                generation++
                job?.cancel()
                mutable.value = HistoryState()
                if (it.user != null) load()
            }
        }
    }
    fun load(page: Int = 1) = request {
        HistoryState(data = repository.history(page))
    }
    fun clear(expectedRevision: Long) {
        if (repository.sessions.state.value.revision != expectedRevision || mutable.value.busy) return
        request {
            repository.clearHistory()
            HistoryState(data = repository.history(1), message = "已清除自己的识别历史")
        }
    }
    private fun request(action: suspend () -> HistoryState) {
        if (repository.sessions.state.value.user == null) return
        val current = ++generation
        job?.cancel()
        mutable.value = mutable.value.copy(busy = true, error = null, message = null)
        job = viewModelScope.launch {
            try {
                val result = action()
                if (current == generation) mutable.value = result
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (current == generation) mutable.value = mutable.value.copy(busy = false, error = e.message ?: "历史操作失败")
            }
        }
    }
}
