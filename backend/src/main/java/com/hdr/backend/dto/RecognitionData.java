package com.hdr.backend.dto;

import java.util.List;

public final class RecognitionData {

    private RecognitionData() {}

    public record RecognitionRecord(long id, Integer predictedDigit, Double confidence, String probabilities,
                                    String modelId, int success, String errorCode, long latencyMs,
                                    String clientType, String createdAt, String predictedText,
                                    Integer verified) {}

    public record RecognitionRecordPage(List<RecognitionRecord> items, int page, int size, long total) {}

    public record RecordFilters(List<String> models, long total) {}

    public record RecognitionVerdict(long id, Integer verified) {}

    public record VerifyRequest(Boolean correct) {}
}
