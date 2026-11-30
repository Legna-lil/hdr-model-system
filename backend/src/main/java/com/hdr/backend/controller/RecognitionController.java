package com.hdr.backend.controller;

import com.hdr.backend.common.ApiResponse;
import com.hdr.backend.dto.AuthData.AuthUserInfo;
import com.hdr.backend.dto.Prediction;
import com.hdr.backend.dto.RecognitionData;
import com.hdr.backend.dto.SequencePrediction;
import com.hdr.backend.repository.RecognitionRecordRepository;
import com.hdr.backend.service.RecognitionService;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import java.util.List;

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

    @PostMapping(value = "/predict-scattered", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<SequencePrediction> scattered(@RequestParam("file") MultipartFile file,
            @RequestHeader(value = "X-Client-Type", defaultValue = "WEB") String clientType,
            @RequestAttribute("authUser") AuthUserInfo user) {
        if (!clientType.equals("WEB") && !clientType.equals("ANDROID"))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "客户端来源不合法");
        var result = service.predictScattered(file, user.id(), clientType);
        return new ApiResponse<>(200, Boolean.FALSE.equals(result.historySaved()) ? "识别完成，但历史保存失败" : "散布识别完成", false, result);
    }

    @PostMapping(value = "/preview", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<Prediction> preview(@RequestParam("file") MultipartFile file,
                                          @RequestAttribute("authUser") AuthUserInfo user) {
        return new ApiResponse<>(200, "实时识别预览", false, service.preview(file, user.id()));
    }

    @PostMapping(value = "/predict-ordered", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<SequencePrediction> ordered(@RequestParam("files") List<MultipartFile> files,
            @RequestParam(required = false) String submissionId,
            @RequestHeader(value = "X-Client-Type", defaultValue = "WEB") String clientType,
            @RequestAttribute("authUser") AuthUserInfo user) {
        if (!clientType.equals("WEB") && !clientType.equals("ANDROID"))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "客户端来源不合法");
        SequencePrediction result = service.predictOrdered(files, user.id(), clientType, submissionId);
        return new ApiResponse<>(200, Boolean.FALSE.equals(result.historySaved()) ? "识别完成，但历史保存失败" : "实时数字串识别完成", false, result);
    }

    @GetMapping("/records")
    public ApiResponse<?> records(@RequestParam(defaultValue = "1") int page,
                                  @RequestParam(defaultValue = "20") int size,
                                  @RequestParam(required = false) String model,
                                  @RequestParam(required = false) String clientType,
                                  @RequestParam(required = false) Integer success,
                                  @RequestAttribute("authUser") AuthUserInfo user) {
        if (page < 1) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "page 必须 ≥ 1");
        if (size < 1 || size > 100) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "size 必须为 1–100");
        if (model != null) {
            model = model.trim();
            if (model.isEmpty()) model = null;
            else if (model.length() > 80) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "model 长度不能超过 80");
        }
        if (clientType != null && !clientType.equals("WEB") && !clientType.equals("ANDROID"))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "clientType 必须为 WEB 或 ANDROID");
        if (success != null && success != 0 && success != 1)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "success 必须为 0 或 1");
        return new ApiResponse<>(200, "识别历史", false, records.findPage(user.id(), page, size, model, clientType, success));
    }

    @GetMapping("/record-filters")
    public ApiResponse<?> recordFilters(@RequestAttribute("authUser") AuthUserInfo user) {
        return new ApiResponse<>(200, "识别记录筛选选项", false, records.findFilters(user.id()));
    }

    @DeleteMapping("/records")
    public ApiResponse<?> clearRecords(@RequestAttribute("authUser") AuthUserInfo user) {
        return new ApiResponse<>(200, "已清除自己的识别历史", false, records.deleteForUser(user.id()));
    }

    @PostMapping("/records/{id}/verify")
    public ApiResponse<?> verify(@PathVariable long id,
                                 @RequestBody(required = false) RecognitionData.VerifyRequest request,
                                 @RequestAttribute("authUser") AuthUserInfo user) {
        if (request == null || request.correct() == null)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "correct 必须为 true 或 false");
        int status = records.verify(user.id(), id, request.correct());
        if (status == -1) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "识别记录不存在");
        if (status == 0) throw new ResponseStatusException(HttpStatus.CONFLICT, "识别失败的记录不能人工判定");
        return new ApiResponse<>(200, request.correct() ? "已标记为正确" : "已标记为错误", false,
            new RecognitionData.RecognitionVerdict(id, request.correct() ? 1 : 0));
    }
}
