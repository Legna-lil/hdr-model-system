package com.example.frontend_android.feature.recognition

import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntSize
import com.example.frontend_android.data.Prediction
import com.example.frontend_android.ui.components.Section
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import android.graphics.BitmapFactory

@Composable
fun RecognitionScreen(loggedIn: Boolean, state: RecognitionState, model: RecognitionViewModel, login: () -> Unit) {
    val resolver = LocalContext.current.contentResolver
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) model.selectImage(resolver, uri)
    }
    if (!loggedIn) {
        Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
            Section("开始手写识别") {
                Text("登录后写下一个0–9数字，即可查看真实模型的识别结果。")
                Button(onClick = login) { Text("前往我的 · 登录 / 注册") }
            }
        }
    } else {
        Column(Modifier.fillMaxSize()) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                val labels = listOf("单数字", "数字串", "实时识别", "散布识别")
                RecognitionMode.entries.forEachIndexed { index, mode ->
                    SegmentedButton(
                        selected = state.mode == mode,
                        onClick = { model.mode(mode) },
                        shape = SegmentedButtonDefaults.itemShape(index, labels.size),
                        contentPadding = PaddingValues(horizontal = 4.dp),
                        icon = {},
                        enabled = !state.busy && !state.drawing
                    ) { Text(labels[index], maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
            }
            if (!state.live) {
                OutlinedButton(onClick = { picker.launch("image/*") }, enabled = !state.busy,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) { Text("上传图片", maxLines = 1) }
            }
            Box(Modifier.weight(1f)) {
                RecognitionWorkspace(state, model::undo, model::clear, model::recognize, model::refreshModel) { modifier ->
                    val bytes = state.uploadedImage
                    val bitmap = remember(bytes) { bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) } }
                    DisposableEffect(bitmap) { onDispose { bitmap?.recycle() } }
                    Box(modifier) {
                        if (bitmap == null) {
                            HandwritingPad(state.strokes, model::begin, model::move, model::end, model::cancelStroke,
                                Modifier.matchParentSize(), state.sequence, state.live, state.scattered)
                        } else {
                            val shape = MaterialTheme.shapes.large
                            Image(bitmap.asImageBitmap(), "上传图片预览",
                                Modifier.matchParentSize().clip(shape).border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape),
                                contentScale = ContentScale.Fit)
                        }
                        if (state.scattered && state.result != null) {
                            val sourceSize = if (bitmap == null) IntSize(InkRenderer.IMAGE_SIZE, InkRenderer.IMAGE_SIZE)
                            else IntSize(bitmap.width, bitmap.height)
                            ScatteredBoxes(state.result.digits, sourceSize, Modifier.matchParentSize())
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ScatteredBoxes(digits: List<Prediction>, sourceSize: IntSize, modifier: Modifier) {
    val measurer = rememberTextMeasurer()
    val color = MaterialTheme.colorScheme.primary
    val style = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onPrimary)
    Canvas(modifier.clipToBounds()) {
        val scale = ContentScale.Fit.computeScaleFactor(
            Size(sourceSize.width.toFloat(), sourceSize.height.toFloat()), size
        ).scaleX
        val origin = Offset((size.width - sourceSize.width * scale) / 2,
            (size.height - sourceSize.height * scale) / 2)
        digits.forEachIndexed { index, result ->
            val box = result.box ?: return@forEachIndexed
            val topLeft = origin + Offset(box.left * scale, box.top * scale)
            val boxSize = Size((box.right - box.left) * scale, (box.bottom - box.top) * scale)
            drawRect(color, topLeft, boxSize, style = Stroke(2.dp.toPx()))
            val label = measurer.measure("${index + 1}: ${result.digit}", style)
            val padding = 2.dp.toPx()
            val labelWidth = label.size.width + 2 * padding
            val labelHeight = label.size.height + 2 * padding
            val labelOrigin = Offset(topLeft.x.coerceIn(0f, (size.width - labelWidth).coerceAtLeast(0f)),
                (topLeft.y - labelHeight).coerceAtLeast(0f))
            drawRect(color, labelOrigin, Size(labelWidth, labelHeight))
            drawText(label, topLeft = labelOrigin + Offset(padding, padding))
        }
    }
}

/** Stateless screen: size is budgeted before drawing, so results never push below the fold. */
@Composable
fun RecognitionWorkspace(state: RecognitionState, onUndo: () -> Unit, onClear: () -> Unit,
                         onRecognize: () -> Unit, onRefreshModel: () -> Unit,
                         pad: @Composable (Modifier) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().testTag("recognition-workspace").padding(horizontal = 16.dp, vertical = 4.dp)) {
        val lensHeight = (maxWidth / 3).coerceAtMost(maxHeight * .25f)
        val landscape = maxWidth >= 440.dp && maxWidth > maxHeight
        val panelHeight = when {
            state.live -> 108.dp
            state.sequence -> (maxHeight - 28.dp - 12.dp - 48.dp - 8.dp - lensHeight).coerceIn(0.dp, 390.dp)
            else -> (maxHeight * .40f).coerceIn(186.dp, 252.dp).coerceAtMost(maxHeight * .53f)
        }
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            StatusLine(state)
            if (landscape) {
                Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    DrawingArea(state, onUndo, onClear, onRecognize, Modifier.weight(1f).fillMaxHeight(), pad)
                    val panel = Modifier.weight(1f).fillMaxHeight()
                    if (state.live) LiveResult(state, panel, onRefreshModel)
                    else PredictionDashboard(state, panel, onRefreshModel)
                }
            } else {
                DrawingArea(state, onUndo, onClear, onRecognize, Modifier.weight(1f).fillMaxWidth(), pad)
                val panel = Modifier.fillMaxWidth().height(panelHeight)
                if (state.live) LiveResult(state, panel, onRefreshModel)
                else PredictionDashboard(state, panel, onRefreshModel)
            }
        }
    }
}

@Composable
private fun DrawingArea(state: RecognitionState, onUndo: () -> Unit, onClear: () -> Unit,
                        onRecognize: () -> Unit, modifier: Modifier, pad: @Composable (Modifier) -> Unit) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val side = minOf(maxWidth, maxHeight, 332.dp)
            pad(if (state.sequence) Modifier.width(maxWidth).height(minOf(maxHeight, maxWidth / 3)) else Modifier.size(side))
        }
        Row(Modifier.fillMaxWidth().height(48.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = onUndo, enabled = state.strokes.isNotEmpty() && !state.drawing && !(state.live && state.busy),
                modifier = Modifier.weight(1f).fillMaxHeight(), shape = MaterialTheme.shapes.medium,
                contentPadding = PaddingValues(horizontal = 8.dp)) { Text("撤销", maxLines = 1) }
            FilledTonalButton(onClick = onClear, enabled = if (state.live) state.strokes.isNotEmpty() && !state.busy
                else state.strokes.isNotEmpty() || state.uploadedImage != null || state.busy,
                modifier = Modifier.weight(1f).fillMaxHeight(), shape = MaterialTheme.shapes.medium,
                contentPadding = PaddingValues(horizontal = 8.dp)) { Text(if (state.uploadedImage != null) "重新书写" else "清空", maxLines = 1) }
            Button(onClick = onRecognize, enabled = !state.busy && !state.drawing &&
                (state.strokes.isNotEmpty() || state.uploadedImage != null) && !(state.live && state.result?.historySaved == true),
                modifier = Modifier.weight(1.45f).fillMaxHeight(), shape = MaterialTheme.shapes.medium,
                contentPadding = PaddingValues(horizontal = 8.dp)) {
                Text(when {
                    state.busy -> "识别中…"
                    state.live && state.result?.historySaved == false -> "重试保存"
                    state.live -> "完成识别"
                    else -> "开始识别"
                }, maxLines = 1)
            }
        }
    }
}

@Composable
private fun LiveResult(state: RecognitionState, modifier: Modifier, onRefreshModel: () -> Unit) {
    val result = state.result?.takeUnless { state.drawing }
    var details by remember(result) { mutableStateOf(false) }
    val text = result?.text ?: state.liveDigits.joinToString("") { it?.toString() ?: "·" }
    OutlinedCard(modifier.testTag("live-result")) {
        Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 4.dp)) {
            Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (result == null) "实时预览" else "最终结果", Modifier.weight(1f),
                    style = MaterialTheme.typography.labelLarge)
                TextButton(onClick = { if (result == null) onRefreshModel() else details = true },
                    contentPadding = PaddingValues(horizontal = 10.dp)) {
                    Text(if (result == null) state.displayedModelName else "概率详情",
                        Modifier.widthIn(max = 170.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Text(text.ifEmpty { "等待书写" }, Modifier.testTag("live-sequence-text"),
                style = MaterialTheme.typography.headlineMedium, fontFamily = FontFamily.Monospace,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    if (details && result != null) AlertDialog(
        onDismissRequest = { details = false },
        title = { Text("各位数字的识别概率") },
        text = { PredictionDashboard(state, Modifier.fillMaxWidth().height(280.dp), onRefreshModel) },
        confirmButton = { TextButton(onClick = { details = false }) { Text("关闭") } }
    )
}

@Composable
private fun StatusLine(state: RecognitionState) {
    var details by remember { mutableStateOf(false) }
    val text = state.error ?: if (state.busy) "正在请求真实模型，请稍候…"
        else if (state.live && state.result?.historySaved == false) "识别完成，历史保存失败，可点重试保存"
        else if (state.result?.historySaved == false) "识别完成，但历史保存失败，请联系管理员查看后端日志。"
        else if (state.live && state.result?.historySaved == true && !state.drawing) "已保存到识别历史"
        else if (state.live && state.livePreviewFailed) "部分预览失败，可继续书写或完成识别"
        else if (state.live) "依次写 1–8 位，数字间留空或稍停"
        else if (state.scattered) "写或上传 1–8 个分开的数字，结果逐行从左到右排列"
        else if (state.model == null && state.result == null) state.modelMessage
        else if (state.sequence) "单行写 1–8 位数字，各位留出间隔"
        else "在画布上写一个 0–9 数字"
    Surface(
        onClick = { details = true },
        modifier = Modifier.fillMaxWidth().height(28.dp),
        shape = MaterialTheme.shapes.small,
        color = if (state.error != null) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceVariant,
        contentColor = if (state.error != null) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant
    ) {
        Box(Modifier.padding(horizontal = 10.dp), contentAlignment = Alignment.CenterStart) {
            Text(text, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    if (details) AlertDialog(onDismissRequest = { details = false }, title = { Text("识别提示") }, text = { Text(text) },
        confirmButton = { TextButton(onClick = { details = false }) { Text("知道了") } })
}
