package com.hdr.backend.controller;

import com.hdr.backend.common.ApiResponse;
import com.hdr.backend.dto.AuthData.AuthUserInfo;
import com.hdr.backend.dto.Prediction;
import com.hdr.backend.repository.RecognitionRecordRepository;
import com.hdr.backend.service.RecognitionService;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/recognition")
public class RecognitionController {
    private final RecognitionService service;
    private final RecognitionRecordRepository records;
    public RecognitionController(RecognitionService service, RecognitionRecordRepository records) { this.service = service; this.records = records; }

    @PostMapping(value = "/predict", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<Prediction> predict(@RequestParam("file") MultipartFile file,
                                          @RequestHeader(value = "X-Client-Type", defaultValue = "WEB") String clientType,
                                          @RequestAttribute("authUser") AuthUserInfo user) {
        if (!clientType.equals("WEB") && !clientType.equals("ANDROID"))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "X-Client-Type 必须为 WEB 或 ANDROID");
        Prediction result = service.predict(file, user.id(), clientType);
        return new ApiResponse<>(200, Boolean.FALSE.equals(result.historySaved()) ? "识别完成，但历史保存失败" : "识别完成", false, result);
    }

    @PostMapping(value="/predict-sequence", consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<?> sequence(@RequestParam("file") MultipartFile file,
            @RequestHeader(value="X-Client-Type",defaultValue="WEB") String clientType,
            @RequestAttribute("authUser") AuthUserInfo user) {
        if (!clientType.equals("WEB") && !clientType.equals("ANDROID")) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"客户端来源不合法");
        return new ApiResponse<>(200,"数字串识别完成",false,service.predictSequence(file,user.id(),clientType));
    }

    @GetMapping("/records")
    public ApiResponse<?> records(@RequestParam(defaultValue = "1") int page,
                                  @RequestParam(defaultValue = "20") int size,
                                  @RequestAttribute("authUser") AuthUserInfo user) {
        if (page < 1) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "page 必须 ≥ 1");
        if (size < 1 || size > 100) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "size 必须为 1–100");
        return new ApiResponse<>(200, "识别历史", false, records.findPage(user.id(), page, size));
    }

    @DeleteMapping("/records")
    public ApiResponse<?> clearRecords(@RequestAttribute("authUser") AuthUserInfo user) {
        return new ApiResponse<>(200, "已清除自己的识别历史", false, records.deleteForUser(user.id()));
    }
}
