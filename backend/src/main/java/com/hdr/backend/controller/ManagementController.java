package com.hdr.backend.controller;
import com.hdr.backend.common.ApiResponse;
import com.hdr.backend.repository.UserRepository;
import com.hdr.backend.service.DemoDataService;
import com.hdr.backend.service.ExperimentService;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.Map;
@RestController
@RequestMapping("/api")
public class ManagementController {
 private final DemoDataService service;
 private final ExperimentService experiments;
 private final UserRepository users;
 public ManagementController(DemoDataService service, ExperimentService experiments, UserRepository users) { this.service=service; this.experiments=experiments; this.users=users; }
 private ApiResponse<?> real(Object data) { return new ApiResponse<>(200,"真实历史实验数据",false,data); }
 @GetMapping("/health") public ApiResponse<?> health() { return new ApiResponse<>(200,"服务正常",false,Map.of("status","UP","stage","week-1")); }
 @GetMapping("/dashboard/summary") public ApiResponse<?> dashboard() { return real(experiments.dashboard()); }
 @GetMapping("/models") public ApiResponse<?> models() { return real(experiments.models()); }
 @GetMapping("/training/tasks") public ApiResponse<?> tasks() { return real(experiments.tasks()); }
 @GetMapping("/training/options") public ApiResponse<?> trainingOptions() { return new ApiResponse<>(200,"真实训练配置选项",false,experiments.trainingOptions()); }
 @GetMapping("/training/tasks/{id}") public ApiResponse<?> task(@PathVariable String id) { return real(experiments.task(id)); }
 @GetMapping("/users") public ApiResponse<?> users(@RequestParam(defaultValue="") String search) { if(search.length()>50) throw new ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST,"搜索内容不能超过 50 字符"); return new ApiResponse<>(200,"真实用户数据",false,users.findAll(search.trim())); }
 @GetMapping("/statistics/summary") public ApiResponse<?> statistics() { return ApiResponse.ok(service.statistics()); }
}
