package com.hdr.backend.controller;

import com.hdr.backend.common.ApiResponse;
import com.hdr.backend.dto.Prediction;
import com.hdr.backend.service.RecognitionService;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/recognition")
public class RecognitionController {
    private final RecognitionService service;
    public RecognitionController(RecognitionService service) { this.service = service; }

    @PostMapping(value = "/predict", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<Prediction> predict(@RequestParam("file") MultipartFile file) {
        return new ApiResponse<>(200, "识别完成", false, service.predict(file));
    }
}
