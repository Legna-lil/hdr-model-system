package com.hdr.backend.controller;

import com.hdr.backend.common.ApiResponse;
import com.hdr.backend.dto.AuthData.AuthUserInfo;
import com.hdr.backend.service.ExperimentService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/models")
public class ModelSelectionController {
    private final ExperimentService service;
    public ModelSelectionController(ExperimentService service) {
        this.service = service;
    }
    @PostMapping("/{id}/activate")
    public ApiResponse<Void> activate(@PathVariable String id, @RequestAttribute("authUser") AuthUserInfo user,
            @RequestHeader(value = "X-Client-Type", defaultValue = "WEB") String clientType) {
        if (!"WEB".equals(clientType))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "仅 PC 网页端可以切换模型");
        service.selectModel(id,user);
        return new ApiResponse<>(200,"已切换当前账号的识别模型",false,null);
    }
    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable String id, @RequestAttribute("authUser") AuthUserInfo user) {
        service.deleteModel(id, user);
        return new ApiResponse<>(200,"模型及权重已删除",false,null);
    }
}
