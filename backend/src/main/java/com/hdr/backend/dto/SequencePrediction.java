package com.hdr.backend.dto;

import java.util.List;

public record SequencePrediction(String text, List<Digit> digits, String modelId, Boolean historySaved, Long recordId) {
    public SequencePrediction(String text, List<Digit> digits, String modelId, Boolean historySaved) {
        this(text, digits, modelId, historySaved, null);
    }
    public double meanConfidence() {
        return digits.stream().mapToDouble(Digit::confidence).average().orElseThrow();
    }
    public record Digit(int prediction, double confidence, List<Double> probabilities, String modelId, List<Integer> box) {}
    public boolean valid(String selected) { return valid(selected, true, true); }

    public boolean validOrdered(String selected) { return valid(selected, false, false); }

    public boolean validScattered(String selected) { return valid(selected, true, false); }

    private boolean valid(String selected, boolean requireBoxes, boolean horizontal) {
        if (text == null || !text.matches("[0-9]{1,8}") || !selected.equals(modelId) || digits == null || digits.size()!=text.length()) return false;
        int previous = -1;
        for (int i=0; i<digits.size(); i++) {
            Digit d = digits.get(i);
            if (d == null || !new Prediction(d.prediction(),d.confidence(),d.probabilities(),d.modelId()).valid()
                || !selected.equals(d.modelId()) || d.prediction()!=text.charAt(i)-'0') return false;
            if (requireBoxes) {
                var box = d.box();
                if (box == null || box.size()!=4 || box.stream().anyMatch(v -> v==null || v<0 || v>4096)
                    || (horizontal && box.get(0)<previous) || box.get(2)<=box.get(0) || box.get(3)<=box.get(1)) return false;
                previous = box.get(2);
            }
        }
        return true;
    }
}
