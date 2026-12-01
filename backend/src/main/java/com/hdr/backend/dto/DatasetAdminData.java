package com.hdr.backend.dto;

import java.util.List;

public final class DatasetAdminData {
    private DatasetAdminData() {}

    public record DatasetSummary(String datasetId, String name, Long ownerId, String datasetVersion,
                                 String splitMode, Integer trainCount, Integer validationCount,
                                 List<Integer> trainClassCounts, List<Integer> validationClassCounts,
                                 Integer imageCount, Boolean trainable, List<String> reasons,
                                 String updatedAt, Integer sampleCount) {}

    public record ImageItem(String name, Integer label, Long size, String thumbnailBase64) {}

    public record ImagePage(String datasetId, String split, Integer page, Integer size, Long total,
                            List<Integer> classCounts, List<ImageItem> items) {}

    public record UploadResult(Integer added, Integer duplicates, Integer trainCount, Integer validationCount,
                               Boolean trainable, List<String> reasons, Integer sampleCount) {}

    public record DeleteResult(Integer deleted, Integer trainCount, Integer validationCount,
                               Boolean trainable, List<String> reasons, Integer sampleCount) {}

    public record DeleteImagesRequest(String split, List<String> names) {}

    public record CreateDatasetRequest(String name) {}
}
