package com.example.frontend_android.feature.history

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.frontend_android.data.Session
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

private fun beijingTime(value: String): String = runCatching {
    val input = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }
    SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("Asia/Shanghai") }
        .format(requireNotNull(input.parse(value)))
}.getOrDefault(value)

@Composable
fun HistoryScreen(session: Session, state: HistoryState, model: HistoryViewModel, login: () -> Unit) {
    var confirm by remember(session.revision) { mutableStateOf(false) }
    LaunchedEffect(session.revision) { if (session.user != null) model.load() }
    if (session.user == null) {
        Column(Modifier.padding(20.dp)) {
            Text("登录后查看自己的识别历史")
            Button(onClick = login) { Text("前往登录") }
        }
        return
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = { model.load() }, enabled = !state.busy) { Text("刷新") }
            TextButton(onClick = { confirm = true }, enabled = !state.busy && state.data.total > 0) { Text("清除全部历史") }
        }
        Text("仅当前账号 · 共 ${state.data.total} 条 · 北京时间", style = MaterialTheme.typography.labelMedium)
        if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        state.message?.let { Text(it) }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!state.busy && state.data.items.isEmpty()) item { Text("暂无识别历史") }
            items(state.data.items, key = { it.id }) { record ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(if (record.success && record.digit == null) "结果 ${record.text} · 平均置信度 ${record.confidence?.let { String.format(Locale.ROOT, "%.2f%%", it * 100) } ?: "—"}" else if (record.success) "结果 ${record.text ?: record.digit} · 单数字置信度 ${String.format(Locale.ROOT, "%.2f", (record.confidence ?: 0.0) * 100)}%" else "识别失败 · 错误码 ${record.errorCode}")
                        Text(beijingTime(record.createdAt), style = MaterialTheme.typography.bodySmall)
                        Text("模型：${record.displayedModelName}", style = MaterialTheme.typography.bodySmall)
                        Text("耗时：${record.latencyMs} ms", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = { model.load(state.data.page - 1) }, enabled = !state.busy && state.data.page > 1) { Text("上一页") }
            Text("第 ${state.data.page} 页", modifier = Modifier.padding(top = 12.dp))
            TextButton(onClick = { model.load(state.data.page + 1) }, enabled = !state.busy && state.data.page.toLong() * 20 < state.data.total) { Text("下一页") }
        }
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false }, title = { Text("清除识别历史") },
        text = { Text("确定清除当前账号的全部识别历史吗？此操作无法恢复，其他用户的历史不受影响。") },
        confirmButton = { TextButton(onClick = { confirm = false; model.clear(session.revision) }) { Text("确认清除") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("取消") } })
}
