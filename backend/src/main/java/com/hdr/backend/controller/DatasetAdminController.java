package com.hdr.backend.controller;

import com.hdr.backend.common.ApiResponse;
import com.hdr.backend.dto.AuthData.AuthUserInfo;
import com.hdr.backend.dto.DatasetAdminData.*;
import com.hdr.backend.service.DatasetAdminService;
import java.util.List;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/admin/datasets")
public class DatasetAdminController {
    private final DatasetAdminService service;

    public DatasetAdminController(DatasetAdminService service) { this.service = service; }

    @GetMapping
    public ApiResponse<List<DatasetSummary>> list(@RequestAttribute("authUser") AuthUserInfo user) {
        return new ApiResponse<>(200, "自定义数据集", false, service.list(user));
    }

    @PostMapping
    public ApiResponse<DatasetSummary> create(@RequestAttribute("authUser") AuthUserInfo user,
                                              @RequestBody CreateDatasetRequest request) {
        DatasetSummary created = service.create(user, request == null ? null : request.name());
        return new ApiResponse<>(200, "已创建数据集，可以开始添加图片", false, created);
    }

    @GetMapping("/{id}/images")
    public ApiResponse<ImagePage> images(@RequestAttribute("authUser") AuthUserInfo user, @PathVariable String id,
                                         @RequestParam(defaultValue = "train") String split,
                                         @RequestParam(defaultValue = "1") int page,
                                         @RequestParam(defaultValue = "60") int size,
                                         @RequestParam(defaultValue = "all") String label) {
        return new ApiResponse<>(200, "数据集图片", false, service.images(user, id, split, page, size, label));
    }

    @PostMapping(value = "/{id}/images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<UploadResult> upload(@RequestAttribute("authUser") AuthUserInfo user, @PathVariable String id,
                                            @RequestParam(defaultValue = "train") String split,
                                            @RequestParam("label") int label,
                                            @RequestParam(value = "files", required = false)
                                            List<MultipartFile> files) {
        UploadResult result = service.upload(user, id, split, label, files);
        return new ApiResponse<>(200, "已添加 " + result.added() + " 张图片", false, result);
    }

    @DeleteMapping("/{id}/images")
    public ApiResponse<DeleteResult> delete(@RequestAttribute("authUser") AuthUserInfo user, @PathVariable String id,
                                            @RequestBody DeleteImagesRequest request) {
        DeleteResult result = service.delete(user, id, request);
        return new ApiResponse<>(200, "已删除 " + result.deleted() + " 张图片", false, result);
    }
}
