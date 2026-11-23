package com.hdr.backend.controller;

import com.hdr.backend.common.ApiResponse;
import com.hdr.backend.dto.AuthData.AuthUserInfo;
import java.util.Map;
import com.hdr.backend.service.TrainingService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/training/jobs")
public class TrainingController {
    private final TrainingService training;
    public TrainingController(TrainingService training){this.training=training;}
    private ApiResponse<?> real(Object data){return new ApiResponse<>(200,"真实训练任务",false,data);}
    @GetMapping public ApiResponse<?> list(@RequestAttribute("authUser") AuthUserInfo user){return real(training.list(user));}
    @GetMapping("/{id}") public ApiResponse<?> get(@PathVariable String id,@RequestAttribute("authUser") AuthUserInfo user){return real(training.get(id,user));}
    @PostMapping public ResponseEntity<?> create(@RequestBody Map<String,Object> parameters,@RequestAttribute("authUser") AuthUserInfo user){return ResponseEntity.accepted().body(real(training.create(parameters,user)));}
    @PostMapping("/{id}/cancel") public ApiResponse<?> cancel(@PathVariable String id,@RequestAttribute("authUser") AuthUserInfo user){return real(training.cancel(id,user));}
    @PostMapping("/{id}/pause") public ApiResponse<?> pause(@PathVariable String id,@RequestAttribute("authUser") AuthUserInfo user){return real(training.pause(id,user));}
    @PostMapping("/{id}/resume") public ApiResponse<?> resume(@PathVariable String id,@RequestAttribute("authUser") AuthUserInfo user){return real(training.resume(id,user));}
    @PostMapping("/{id}/snapshots") public ResponseEntity<?> snapshot(@PathVariable String id,@RequestBody(required=false) Map<String,String> body,@RequestAttribute("authUser") AuthUserInfo user){return ResponseEntity.status(201).body(new ApiResponse<>(201,"已存储权重快照",false,training.snapshot(id,body==null?null:body.get("source"),user)));}
}
