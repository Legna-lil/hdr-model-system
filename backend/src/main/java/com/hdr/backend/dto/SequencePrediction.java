package com.hdr.backend.dto;

import java.util.List;

public record SequencePrediction(String text, List<Digit> digits, String modelId, Boolean historySaved) {
    public double meanConfidence() {
        return digits.stream().mapToDouble(Digit::confidence).average().orElseThrow();
    }
    public record Digit(int prediction, double confidence, List<Double> probabilities, String modelId, List<Integer> box) {}
    public boolean valid(String selected) {
        if (text == null || !text.matches("[0-9]{1,8}") || !selected.equals(modelId) || digits == null || digits.size()!=text.length()) return false;
        int previous = -1;
        for (int i=0; i<digits.size(); i++) {
            Digit d = digits.get(i);
            if (d == null || !new Prediction(d.prediction(),d.confidence(),d.probabilities(),d.modelId()).valid()
                || !selected.equals(d.modelId()) || d.prediction()!=text.charAt(i)-'0' || d.box()==null || d.box().size()!=4
                || d.box().stream().anyMatch(v -> v==null || v<0 || v>4096)
                || d.box().get(0)<previous || d.box().get(2)<=d.box().get(0) || d.box().get(3)<=d.box().get(1)) return false;
            previous=d.box().get(2);
        }
        return true;
    }
}
