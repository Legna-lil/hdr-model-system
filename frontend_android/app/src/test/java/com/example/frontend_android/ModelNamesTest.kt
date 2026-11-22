package com.example.frontend_android

import com.example.frontend_android.data.ActiveModel
import com.example.frontend_android.data.HistoryPage
import com.example.frontend_android.data.HistoryRecord
import com.example.frontend_android.data.Prediction
import com.example.frontend_android.feature.recognition.RecognitionState
import org.junit.Assert.assertEquals
import org.junit.Test

class ModelNamesTest {
    private val emnist = ActiveModel("model-train-emnist", "lenet-emnist-v1")
    private val mnist = ActiveModel("model-train-mnist", "lenet-mnist-002")

    @Test fun recognitionUsesTheNameOfTheModelThatProducedTheResult() {
        val state = RecognitionState(model = emnist, choices = listOf(emnist, mnist))
        val result = Prediction(7, 1f, emptyList(), mnist.id)
        assertEquals("lenet-emnist-v1", state.displayedModelName)
        assertEquals("lenet-mnist-002", state.copy(result = result).displayedModelName)
        assertEquals("lenet-mnist-002", state.copy(result = result.copy(text = "77")).displayedModelName)
        assertEquals("deleted-model", state.copy(result = result.copy(modelId = "deleted-model")).displayedModelName)
    }

    @Test fun historyShowsCatalogueNamesAndKeepsUnknownModelIds() {
        val records = listOf(emnist.id, mnist.id, "deleted-model").mapIndexed { index, id ->
            HistoryRecord(index.toLong(), "", 7, 1.0, id, true, "", 10)
        }
        val items = HistoryPage(items = records).withModelNames(listOf(emnist, mnist)).items
        assertEquals(listOf("lenet-emnist-v1", "lenet-mnist-002", "deleted-model"), items.map { it.displayedModelName })
        assertEquals(records.map { it.modelId }, items.map { it.modelId })
        assertEquals("missing-name", ActiveModel("missing-name", "").displayName)
    }
}
