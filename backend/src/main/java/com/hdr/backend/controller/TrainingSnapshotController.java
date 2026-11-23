package com.hdr.backend.controller;

import com.hdr.backend.common.ApiResponse;
import com.hdr.backend.dto.AuthData.AuthUserInfo;
import com.hdr.backend.service.TrainingService;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/training/snapshots")
public class TrainingSnapshotController {
    private final TrainingService training;
    public TrainingSnapshotController(TrainingService training){this.training=training;}
    @GetMapping public ApiResponse<?> list(@RequestAttribute("authUser") AuthUserInfo user){
        return new ApiResponse<>(200,"真实权重快照",false,training.snapshots(user));
    }
}
