package com.hdr.backend.dto;

import java.util.List;
import java.util.Map;
import com.hdr.backend.dto.ExperimentData.EpochMetric;

public final class TrainingData {
    private TrainingData() {}
    public record Parameters(String datasetId, String modelType, Integer epochs, Integer batchSize,
                             Double learningRate, String optimizer, String scheduler, Long seed, String experimentName, String modelName) {}
    public record Job(String id, String name, Long ownerId, String ownerName, String status,
                      String createdAt, String updatedAt, String startedAt, String finishedAt,
                      Parameters parameters, Map<String,Object> config, String datasetName,
                      List<EpochMetric> metrics, Integer progress, Integer epochCount, Double bestAccuracy,
                      Integer bestEpoch, String error, List<String> logs) {}
}
