package com.hdr.backend.dto;

import java.util.List;

public record Prediction(int prediction, double confidence, List<Double> probabilities, String modelId,
                         Boolean historySaved, Long recordId) {
    public Prediction(int prediction, double confidence, List<Double> probabilities, String modelId) {
        this(prediction, confidence, probabilities, modelId, null, null);
    }
    public Prediction(int prediction, double confidence, List<Double> probabilities, String modelId, Boolean historySaved) {
        this(prediction, confidence, probabilities, modelId, historySaved, null);
    }
    public boolean valid() {
        if (prediction < 0 || prediction > 9 || !Double.isFinite(confidence) || confidence < 0 || confidence > 1
            || modelId == null || modelId.isBlank() || probabilities == null || probabilities.size() != 10) return false;
        double sum = 0;
        for (Double value : probabilities) {
            if (value == null || !Double.isFinite(value) || value < 0 || value > 1) return false;
            sum += value;
        }
        return Math.abs(sum - 1) < 0.001 && Math.abs(confidence - probabilities.get(prediction)) < 0.001;
    }
}
