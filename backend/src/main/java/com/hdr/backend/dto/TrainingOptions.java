package com.hdr.backend.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import java.util.Map;

/** Python is authoritative for identifiers, defaults, constraints and compatibility. */
public record TrainingOptions(List<Dataset> datasets, List<ModelType> modelTypes,
                              List<Compatibility> compatibility, Map<String, Object> defaults,
                              Map<String, Map<String, Object>> constraints,
                              List<String> optimizers, List<String> schedulers, boolean onlineTrainingAvailable) {
    public record Dataset(String datasetId, String name, String description, String taskType,
                          List<Integer> inputShape, Integer numClasses, List<String> classNames,
                          Map<String, List<Double>> normalization, Map<String, Object> preprocessing,
                          List<String> supportedSplits, String availability, String datasetVersion,
                          @JsonInclude(JsonInclude.Include.NON_NULL) String source,
                          @JsonInclude(JsonInclude.Include.NON_NULL) List<Integer> classCounts,
                          @JsonInclude(JsonInclude.Include.NON_NULL) Integer trainCount,
                          @JsonInclude(JsonInclude.Include.NON_NULL) Integer validationCount,
                          @JsonInclude(JsonInclude.Include.NON_NULL) Integer sampleCount,
                          @JsonInclude(JsonInclude.Include.NON_NULL) String splitMode,
                          @JsonInclude(JsonInclude.Include.NON_NULL) List<String> validationStrategies,
                          @JsonInclude(JsonInclude.Include.NON_NULL) String defaultValidationStrategy,
                          @JsonInclude(JsonInclude.Include.NON_NULL) Boolean trainable,
                          @JsonInclude(JsonInclude.Include.NON_NULL) List<String> reasons) {}
    public record ModelType(String modelType, String name, String description, Integer inputChannels,
                            List<Integer> inputSize, Integer numClasses, List<String> supportedTaskTypes,
                            Map<String, Object> requiredPreprocessing, String availability) {}
    public record Compatibility(String datasetId, String modelType, boolean compatible,
                                List<String> reasons, String inferenceNote) {}
}
