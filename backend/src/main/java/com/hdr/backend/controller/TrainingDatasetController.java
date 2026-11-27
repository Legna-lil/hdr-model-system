package com.hdr.backend.controller;

import com.hdr.backend.common.ApiResponse;
import com.hdr.backend.dto.AuthData.AuthUserInfo;
import com.hdr.backend.dto.TrainingData.DatasetImport;
import com.hdr.backend.service.TrainingService;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
public class TrainingDatasetController {
    private final TrainingService training;

    public TrainingDatasetController(TrainingService training) { this.training = training; }

    @PostMapping(value = "/api/training/datasets", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<DatasetImport> upload(@RequestParam("file") MultipartFile file,
            @RequestParam("name") String name, @RequestParam(defaultValue = "true") boolean validateOnly,
            @RequestAttribute("authUser") AuthUserInfo user) {
        return new ApiResponse<>(200, validateOnly ? "数据集预检完成" : "数据集导入完成", false,
            training.uploadDataset(file, name, validateOnly, user));
    }
}
