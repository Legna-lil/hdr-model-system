package com.example.frontend_android

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntSize
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.frontend_android.data.Prediction
import com.example.frontend_android.data.DigitBox
import com.example.frontend_android.feature.recognition.*
import com.example.frontend_android.ui.theme.Frontend_androidTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class RecognitionLayoutTest {
    @get:Rule val compose = createComposeRule()

    @Test fun fingerStrokeAndWholeStrokeUndoWorkAfterRecomposition() {
        val ink = Drawing()
        val state = mutableStateOf(RecognitionState())
        fun update(drawing: Boolean) { state.value = state.value.copy(strokes = ink.strokes, drawing = drawing) }
        compose.setContent {
            Frontend_androidTheme(dynamicColor = false) {
                RecognitionWorkspace(state.value,
                    onUndo = { ink.undo(); update(false) }, onClear = { ink.clear(); update(false) },
                    onRecognize = {}, onRefreshModel = {}) { modifier ->
                    HandwritingPad(state.value.strokes,
                        { x, y -> ink.begin(x, y); update(true) }, { x, y -> ink.move(x, y); update(true) },
                        { ink.end(); update(false) }, { ink.cancelStroke(); update(false) }, modifier)
                }
            }
        }
        compose.onNodeWithTag("handwriting-pad").performTouchInput {
            down(center - Offset(40f, 40f))
        }
        compose.waitForIdle()
        compose.onNodeWithTag("handwriting-pad").performTouchInput {
            moveTo(center)
        }
        compose.waitForIdle()
        compose.onNodeWithTag("handwriting-pad").performTouchInput {
            moveTo(center + Offset(40f, 50f))
            up()
        }
        compose.runOnIdle { assertEquals(1, ink.strokes.size); assertTrue(ink.strokes.first().size >= 3) }
        compose.onNodeWithText("开始识别").assertIsEnabled()
        compose.onNodeWithText("撤销").performClick()
        compose.runOnIdle { assertTrue(ink.isEmpty) }
        compose.onNodeWithText("开始识别").assertIsNotEnabled()
    }

    @Test fun canvasControlsAndAllTenGaugesFitWithoutScrolling() {
        val initial = RecognitionState(
            strokes = listOf(listOf(InkPoint(.28f,.24f), InkPoint(.5f,.18f), InkPoint(.68f,.23f), InkPoint(.73f,.32f),
                InkPoint(.65f,.42f), InkPoint(.44f,.48f), InkPoint(.65f,.49f), InkPoint(.74f,.6f),
                InkPoint(.72f,.72f), InkPoint(.57f,.81f), InkPoint(.39f,.81f), InkPoint(.25f,.74f))),
            result = Prediction(3, .7f, listOf(0f,0f,.14f,.7f,0f,.15f,0f,.01f,0f,0f), "layout-fixture-model"),
        )
        val state = mutableStateOf(initial)
        var submitted = false
        compose.setContent {
            Frontend_androidTheme(dynamicColor = false) {
                // Reserve more chrome than the real header/nav: the test must fit on Medium Phone.
                Column(Modifier.fillMaxSize()) {
                    Text("UI布局测试 · 示例概率", Modifier.fillMaxWidth().height(80.dp).padding(16.dp))
                    Box(Modifier.weight(1f)) {
                        RecognitionWorkspace(state.value, onUndo = {},
                            onClear = { state.value = RecognitionState() },
                            onRecognize = { submitted = true; state.value = state.value.copy(busy = true, result = null) },
                            onRefreshModel = {}) { modifier ->
                            HandwritingPad(state.value.strokes, { _, _ -> }, { _, _ -> }, {}, {}, modifier)
                        }
                    }
                    NavigationBar(Modifier.testTag("test-navigation")) { Text("数字识别     我的", Modifier.padding(20.dp)) }
                }
            }
        }
        compose.onNodeWithTag("handwriting-pad").assertIsDisplayed()
        compose.onNodeWithTag("recognition-workspace").assert(SemanticsMatcher.keyNotDefined(SemanticsActions.ScrollBy))
        for (label in listOf("撤销", "清空", "开始识别")) compose.onNodeWithText(label).assertIsDisplayed()
        for (digit in 0..9) compose.onNodeWithTag("gauge-$digit").assertIsDisplayed()
        compose.onNodeWithText("layout-fixture-model").assertIsDisplayed()
        val pad = compose.onNodeWithTag("handwriting-pad").fetchSemanticsNode().boundsInRoot
        assertEquals(pad.width, pad.height, 1f)
        val navigationTop = compose.onNodeWithTag("test-navigation").fetchSemanticsNode().boundsInRoot.top
        val bottomGauge = (0..9).maxOf { compose.onNodeWithTag("gauge-$it").fetchSemanticsNode().boundsInRoot.bottom }
        assertTrue("All probabilities must be above the bottom navigation", bottomGauge <= navigationTop)
        screenshot("recognition-dashboard.png")

        compose.onNodeWithText("开始识别").performClick()
        assertTrue(submitted)
        compose.onNodeWithText("识别中…").assertIsDisplayed().assertIsNotEnabled()
        compose.onNodeWithTag("prediction-result").assertIsDisplayed()
        compose.onNodeWithText("清空").performClick()
        compose.onNodeWithText("开始识别").assertIsNotEnabled()
        compose.onNodeWithText("等待识别").assertIsDisplayed()
        screenshot("recognition-empty.png")
    }

    private fun screenshot(name: String) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File(context.cacheDir, name)
        file.outputStream().use { compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun scatteredBoxesFollowPixelCoordinatesOfFittedImage() {
        val prediction = Prediction(7, 1f, List(10) { if (it == 7) 1f else 0f },
            "layout-fixture-model", box = DigitBox(50, 25, 100, 50))
        var boxColor = 0
        compose.setContent {
            Frontend_androidTheme(dynamicColor = false) {
                boxColor = MaterialTheme.colorScheme.primary.toArgb()
                ScatteredBoxes(listOf(prediction), IntSize(200, 100),
                    Modifier.size(200.dp).background(Color.White).testTag("scattered-boxes"))
            }
        }
        val overlay = compose.onNodeWithTag("scattered-boxes").captureToImage().asAndroidBitmap()
        val x = overlay.width * 3 / 8
        assertEquals(boxColor, overlay.getPixel(x, overlay.height / 2))
        assertEquals(android.graphics.Color.WHITE, overlay.getPixel(x, overlay.height / 4))
    }

    @Test fun sequenceDashboardKeepsLargeGaugesAndAllowsSelectingEveryPosition() {
        val digits = (0..7).map { digit -> Prediction(digit, 1f, List(10) { if (it==digit) 1f else 0f }, "layout-fixture-model") }
        val state = RecognitionState(mode = RecognitionMode.SEQUENCE, result = digits.first().copy(text = "01234567", digits = digits))
        compose.setContent {
            Frontend_androidTheme(dynamicColor = false) {
                Column(Modifier.fillMaxSize()) {
                    Text("UI布局测试 · 示例概率", Modifier.height(160.dp))
                    Box(Modifier.weight(1f)) {
                        RecognitionWorkspace(state, {}, {}, {}, {}) { modifier ->
                            HandwritingPad(emptyList(), { _, _ -> }, { _, _ -> }, {}, {}, modifier)
                        }
                    }
                    NavigationBar { Text("数字识别  识别历史  我的") }
                }
            }
        }
        compose.onNodeWithText("01234567").assertIsDisplayed()
        compose.onNodeWithTag("recognition-workspace").assert(SemanticsMatcher.keyNotDefined(SemanticsActions.ScrollBy))
        for (label in listOf("撤销", "清空", "开始识别")) compose.onNodeWithText(label).assertIsDisplayed()
        for (digit in 0..9) compose.onNodeWithTag("gauge-$digit").assertIsDisplayed()
        val gauge = compose.onNodeWithTag("gauge-0").fetchSemanticsNode().boundsInRoot
        assertTrue("Sequence primary gauge must retain at least 160dp height", gauge.height >= with(compose.density) { 160.dp.toPx() })
        compose.onNodeWithText("第1位 ▾").performClick()
        compose.onNodeWithText("第8位：7 · 100.0%").performClick()
        compose.onNodeWithText("第8位 ▾").assertIsDisplayed()
        compose.onNodeWithTag("gauge-7").assertContentDescriptionEquals("预测数字7，概率100.00%")
        screenshot("sequence-dashboard.png")
    }

    @Test fun liveCanvasKeepsOrderedPreviewAndFinishVisibleWithoutScrolling() {
        val state = RecognitionState(
            mode = RecognitionMode.LIVE,
            strokes = listOf(listOf(InkPoint(.8f, .2f)), listOf(InkPoint(.2f, .8f))),
            liveDigits = listOf(8, 2, null, 7, 6, 4, 2, 0)
        )
        compose.setContent {
            Frontend_androidTheme(dynamicColor = false) {
                Column(Modifier.fillMaxSize()) {
                    Text("实时模式布局测试", Modifier.height(160.dp))
                    Box(Modifier.weight(1f)) {
                        RecognitionWorkspace(state, {}, {}, {}, {}) { modifier ->
                            HandwritingPad(state.strokes, { _, _ -> }, { _, _ -> }, {}, {}, modifier, live = true)
                        }
                    }
                    NavigationBar(Modifier.testTag("test-navigation")) { Text("数字识别  识别历史  我的") }
                }
            }
        }
        compose.onNodeWithTag("recognition-workspace").assert(SemanticsMatcher.keyNotDefined(SemanticsActions.ScrollBy))
        val pad = compose.onNodeWithTag("handwriting-pad").fetchSemanticsNode().boundsInRoot
        assertEquals(pad.width, pad.height, 1f)
        compose.onNodeWithText("撤销").assertIsDisplayed()
        compose.onNodeWithText("清空").assertIsDisplayed()
        compose.onNodeWithText("完成识别").assertIsDisplayed().assertIsEnabled()
        val preview = compose.onNodeWithText("82·76420").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val navigation = compose.onNodeWithTag("test-navigation").fetchSemanticsNode().boundsInRoot
        assertTrue(preview.bottom <= navigation.top)
    }
}
