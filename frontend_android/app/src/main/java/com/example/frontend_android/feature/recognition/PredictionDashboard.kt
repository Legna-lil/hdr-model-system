package com.example.frontend_android.feature.recognition

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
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

@Composable
fun PredictionDashboard(state: RecognitionState, modifier: Modifier = Modifier, onRefreshModel: () -> Unit) {
    var selected by remember(state.result) { mutableIntStateOf(0) }
    val result = state.result?.digits?.getOrNull(selected) ?: state.result
    val alternatives = if (result == null) List<Int?>(9) { null }
        else (0..9).filter { it != result.digit }.sortedByDescending { result.probabilities[it] }
    OutlinedCard(
        modifier.testTag("prediction-result"),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceVariant,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant) {
                Row(Modifier.fillMaxWidth().height(32.dp).clickable(onClickLabel = "刷新当前模型", onClick = onRefreshModel).padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text(if (result == null) "当前模型" else "本次模型", style = MaterialTheme.typography.labelSmall)
                    Text(state.displayedModelName, Modifier.weight(1f),
                        style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("↻", color = MaterialTheme.colorScheme.primary, fontSize = 20.sp)
                }
            }
            state.result?.text?.let { text ->
                var expanded by remember { mutableStateOf(false) }
                Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(text, Modifier.weight(1f).padding(start = 5.dp), style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.primary, maxLines = 1)
                    Box {
                        FilledTonalButton(onClick = { expanded = true }, contentPadding = PaddingValues(horizontal = 10.dp)) {
                            Text("第${selected+1}位 ▾", maxLines = 1)
                        }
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
    val color = if (primary) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant
    val track = if (primary) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.outlineVariant
    val gaugeSurface = MaterialTheme.colorScheme.surface
    val formatted = probability?.let { String.format(Locale.ROOT, "%.2f%%", it * 100) }
    BoxWithConstraints(modifier.testTag("gauge-${digit ?: "pending"}").semantics(mergeDescendants = true) {
        contentDescription = if (digit == null) "尚无识别结果" else "${if (primary) "预测数字" else "数字"}$digit，概率$formatted"
    }, contentAlignment = Alignment.Center) {
        val diameter = minOf(maxWidth, maxHeight)
        val compact = diameter < 52.dp
        Canvas(Modifier.fillMaxSize()) {
            val stroke = if (primary) 8.dp.toPx() else 2.2.dp.toPx()
            val diameter = (min(size.width, size.height) - stroke * 2).coerceAtLeast(0f)
            val origin = Offset((size.width - diameter) / 2, (size.height - diameter) / 2)
            val arcSize = Size(diameter, diameter)
            if (primary && diameter > stroke * 2) drawCircle(
                Brush.radialGradient(listOf(gaugeSurface, track), center = center, radius = diameter / 2),
                radius = (diameter - stroke) / 2
            )
            drawArc(track, 135f, 270f, false,
                origin, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
            if (probability != null && probability > 0f) drawArc(color, 135f, 270f * probability.coerceIn(0f, 1f), false,
                origin, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
        }
        val numberSize = if (primary) (diameter.value * .32f).coerceIn(20f, 52f).sp else if (compact) 11.sp else 15.sp
        val probabilitySize = if (primary) 13.sp else if (compact) 8.sp else 10.sp
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(digit?.toString() ?: if (primary) "?" else "—", fontSize = numberSize, lineHeight = numberSize,
                fontWeight = FontWeight.Bold, color = color, maxLines = 1)
            Text(formatted ?: if (primary) "等待识别" else "—", fontSize = probabilitySize,
                lineHeight = probabilitySize, color = color, maxLines = 1)
        }
    }
}
