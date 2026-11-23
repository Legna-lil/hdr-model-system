package com.hdr.backend.dto;

import java.util.List;
import java.util.Map;

public final class ExperimentData {
    private ExperimentData() {}
    public record Parameters(String dataset, String model, Integer epochs, Integer batchSize, Double learningRate) {}
    public record EpochMetric(int epoch, Double trainLoss, Double trainAccuracy, Double testLoss, Double testAccuracy, Double learningRate) {}
    public record Weight(String fileName, String path, String type, String role, boolean exists, Long sizeBytes, String modifiedAt, boolean active) {}
    public record Task(String id, String name, String model, String dataset, String kind, String status,
                       Integer configuredEpochs, int epochCount, Integer progress, Double bestAccuracy, Integer bestEpoch,
                       Parameters parameters, Map<String, Object> config, List<EpochMetric> metrics,
                       List<Integer> epochs, List<Double> loss, List<Double> accuracy, List<String> logs,
                       List<Weight> weights, String trainedAt, String experimentId, String datasetId,
                       String datasetVersion, String modelType, Map<String, Object> trainingConfig,
                       List<Weight> weightsMetadata, Long ownerId) {}
    public record Model(String id, String name, String architecture, String version, String trainedAt,
                        Double accuracy, Integer bestEpoch, String experimentId, String weightType,
                        String metricSource, boolean active, List<Weight> weights, Long ownerId, String datasetId,
                        String defaultWeight, Boolean snapshot, String snapshotSource, String jobId) {}
    public record Dashboard(int modelCount, long activeModels, int trainingTasks, Double bestAccuracy,
                            Integer bestEpoch, List<Task> recentTasks) {}
}
