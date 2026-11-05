package com.example.frontend_android.feature.account

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.frontend_android.core.ClientRules
import com.example.frontend_android.data.HdrRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AccountState(val busy: Boolean = false, val message: String? = null, val error: Boolean = false,
                        val checking: Boolean = false, val connection: String = "尚未检查", val connected: Boolean? = null)

class AccountViewModel(private val repository: HdrRepository) : ViewModel() {
    val session = repository.sessions.state
    private val mutable = MutableStateFlow(AccountState())
    val state = mutable.asStateFlow()
    private var operation: Job? = null
    private var connectionJob: Job? = null
    private var operationGeneration = 0L
    private var connectionGeneration = 0L

    fun connect() {
        if (session.value.token != null) restore()
        checkConnection()
    }
    private fun perform(block: suspend () -> Unit) {
        if (mutable.value.busy) return
        val generation = ++operationGeneration
        mutable.update { it.copy(busy = true, message = null, error = false) }
        operation = viewModelScope.launch {
            try { block() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (generation == operationGeneration) mutable.update { it.copy(message = e.message ?: "操作失败，请稍后重试", error = true) } }
            finally { if (generation == operationGeneration) mutable.update { it.copy(busy = false) } }
        }
    }
    fun login(username: String, password: String) {
        if (username.isBlank() || password.isBlank()) { message("请输入用户名和密码", true); return }
        perform { repository.login(username, password); message("登录成功") }
    }
    fun register(username: String, password: String, nickname: String, confirmation: String) {
        ClientRules.registration(username, password, nickname, confirmation)?.let { message(it, true); return }
        perform {
            repository.register(username, password, nickname)
            message("注册成功，请切换到登录并使用新账号登录")
        }
    }
    fun restore() = perform { repository.identify(); message("身份已确认") }
    fun changePassword(old: String, new: String, confirmation: String) {
        ClientRules.changePassword(old, new, confirmation)?.let { message(it, true); return }
        perform { repository.changePassword(old, new); message("密码修改成功，请重新登录") }
    }
    fun logout() {
        operationGeneration++
        operation?.cancel()
        repository.sessions.logout()
        mutable.update { it.copy(busy = false, message = "已退出登录", error = false) }
    }
    fun deactivate(password: String, confirmation: String) {
        ClientRules.cancellation(password, confirmation)?.let { message(it, true); return }
        perform { repository.deactivate(password); message("账号已注销，无法再使用该账号登录") }
    }
    fun saveServer(value: String) {
        if (mutable.value.busy) return
        try {
            repository.sessions.server(value)
            message("服务地址已保存；更换服务后需重新登录")
            checkConnection()
        } catch (e: IllegalArgumentException) { message(e.message ?: "地址无效", true) }
    }
    fun checkConnection() {
        val generation = ++connectionGeneration
        connectionJob?.cancel()
        mutable.update { it.copy(checking = true, connected = null, connection = "正在检查Spring Boot…") }
        connectionJob = viewModelScope.launch {
            try {
                repository.health()
                if (generation == connectionGeneration) mutable.update { it.copy(connection = "Spring Boot已连接", connected = true) }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (generation == connectionGeneration) mutable.update { it.copy(connection = e.message ?: "服务未连接", connected = false) } }
            finally { if (generation == connectionGeneration) mutable.update { it.copy(checking = false) } }
        }
    }
    fun dismissMessage() { mutable.update { it.copy(message = null) } }
    private fun message(value: String, error: Boolean = false) { mutable.update { it.copy(message = value, error = error) } }
}
