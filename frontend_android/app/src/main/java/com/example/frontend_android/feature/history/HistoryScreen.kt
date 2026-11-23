package com.example.frontend_android.feature.history

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.frontend_android.data.HistoryRecord
import com.example.frontend_android.data.Session
import com.example.frontend_android.ui.components.Notice
import com.example.frontend_android.ui.components.Section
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
        Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
            Section("识别历史") {
                Text("登录后查看自己的识别历史")
                Button(onClick = login) { Text("前往登录") }
            }
        }
        return
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.secondaryContainer) {
            Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 8.dp)) {
                Text("共 ${state.data.total} 条", style = MaterialTheme.typography.titleMedium)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("仅当前账号 · 北京时间", Modifier.weight(1f), style = MaterialTheme.typography.labelSmall)
                    TextButton(onClick = { model.load() }, enabled = !state.busy, contentPadding = PaddingValues(8.dp)) { Text("刷新") }
                    TextButton(onClick = { confirm = true }, enabled = !state.busy && state.data.total > 0,
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        contentPadding = PaddingValues(8.dp)) { Text("清除全部历史") }
                }
            }
        }
        if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        state.error?.let { Notice(it, error = true) }
        state.message?.let { Notice(it) }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!state.busy && state.data.items.isEmpty() && state.error == null) item { Notice("暂无识别历史") }
            items(state.data.items, key = { it.id }) { record ->
                HistoryCard(record)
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

@Composable
private fun HistoryCard(record: HistoryRecord) {
    val palette = MaterialTheme.colorScheme
    val mutedStyle = MaterialTheme.typography.bodySmall
    val confidence = record.confidence?.let { String.format(Locale.ROOT, "%.2f%%", it * 100) } ?: "—"
    OutlinedCard(
        Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
        colors = CardDefaults.outlinedCardColors(containerColor = palette.surface),
        border = BorderStroke(1.dp, palette.outlineVariant)
    ) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (record.success) record.text ?: record.digit?.toString() ?: "—" else "识别失败",
                    Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                Surface(shape = MaterialTheme.shapes.small,
                    color = if (record.success) palette.tertiaryContainer else palette.errorContainer,
                    contentColor = if (record.success) palette.onTertiaryContainer else palette.onErrorContainer) {
                    Text(if (record.success) "成功" else "错误码 ${record.errorCode}", Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelMedium)
                }
            }
            if (record.success) {
                Text("${if (record.digit == null) "平均置信度" else "单数字置信度"} $confidence",
                    style = mutedStyle, color = palette.onSurfaceVariant)
            }
            Text("模型：${record.displayedModelName}", style = mutedStyle, color = palette.onSurfaceVariant)
            Text("${beijingTime(record.createdAt)} · 耗时 ${record.latencyMs} ms", style = mutedStyle, color = palette.onSurfaceVariant)
        }
    }
}
