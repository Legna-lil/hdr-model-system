package com.example.frontend_android.feature.recognition

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.min

private val ResultGreen = Color(0xFF31965E)

@Composable
fun PredictionDashboard(state: RecognitionState, modifier: Modifier = Modifier, onRefreshModel: () -> Unit) {
    var selected by remember(state.result) { mutableStateOf(0) }
    val result = state.result?.digits?.getOrNull(selected) ?: state.result
    val alternatives = if (result == null) List<Int?>(9) { null }
        else (0..9).filter { it != result.digit }.sortedByDescending { result.probabilities[it] }
    Card(modifier.testTag("prediction-result"), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth().height(30.dp).clickable(onClickLabel = "刷新当前模型", onClick = onRefreshModel),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(if (result == null) "当前模型" else "本次模型", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(result?.modelId ?: state.model?.id ?: "未获取 · 点此重试", Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("↻", color = MaterialTheme.colorScheme.primary, fontSize = 20.sp)
            }
            state.result?.text?.let { text ->
                var expanded by remember { mutableStateOf(false) }
                Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(text, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, maxLines = 1)
                    Box {
                        TextButton(onClick = { expanded = true }) { Text("第${selected+1}位 ▾") }
                        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                            state.result.digits.forEachIndexed { index, digit ->
                                DropdownMenuItem(text = { Text("第${index+1}位：${digit.digit} · ${String.format(Locale.ROOT, "%.1f%%",digit.confidence*100)}") },
                                    onClick = { selected = index; expanded = false })
                            }
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                ProbabilityGauge(result?.digit, result?.confidence, true, Modifier.weight(.42f).fillMaxHeight())
                Column(Modifier.weight(.58f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    alternatives.chunked(3).forEach { digits ->
                        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            digits.forEach { digit -> ProbabilityGauge(digit, digit?.let { result?.probabilities?.get(it) }, false, Modifier.weight(1f).fillMaxHeight()) }
                        }
                    }
                }
            }
            Text("模型概率不代表结果一定正确", Modifier.align(Alignment.CenterHorizontally), fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

@Composable
private fun ProbabilityGauge(digit: Int?, probability: Float?, primary: Boolean, modifier: Modifier) {
    val color = if (primary) ResultGreen else MaterialTheme.colorScheme.onSurfaceVariant
    val formatted = probability?.let { String.format(Locale.ROOT, "%.2f%%", it * 100) }
    Box(modifier.testTag("gauge-${digit ?: "pending"}").semantics(mergeDescendants = true) {
        contentDescription = if (digit == null) "尚无识别结果" else "${if (primary) "预测数字" else "数字"}$digit，概率$formatted"
    }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = if (primary) 9.dp.toPx() else 3.dp.toPx()
            val diameter = (min(size.width, size.height) - stroke * 2).coerceAtLeast(0f)
            val origin = Offset((size.width - diameter) / 2, (size.height - diameter) / 2)
            val arcSize = Size(diameter, diameter)
            drawArc(if (primary) ResultGreen.copy(alpha = .18f) else color.copy(alpha = .16f), 135f, 270f, false,
                origin, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
            if (probability != null && probability > 0f) drawArc(color, 135f, 270f * probability.coerceIn(0f, 1f), false,
                origin, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(digit?.toString() ?: if (primary) "?" else "—", fontSize = if (primary) 42.sp else 14.sp,
                fontWeight = FontWeight.Bold, color = color, maxLines = 1)
            Text(formatted ?: if (primary) "等待识别" else "—", fontSize = if (primary) 13.sp else 9.sp,
                color = color, maxLines = 1)
        }
    }
}
