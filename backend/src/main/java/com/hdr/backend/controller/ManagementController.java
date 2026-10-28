package com.hdr.backend.controller;
import com.hdr.backend.common.ApiResponse;
import com.hdr.backend.service.DemoDataService;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.util.Map;
@RestController
@RequestMapping("/api")
public class ManagementController {
 private final DemoDataService service;
 public ManagementController(DemoDataService service) { this.service=service; }
 @GetMapping("/health") public ApiResponse<?> health() { return new ApiResponse<>(200,"服务正常",false,Map.of("status","UP","stage","week-1")); }
 @GetMapping("/dashboard/summary") public ApiResponse<?> dashboard() { return ApiResponse.ok(service.dashboard()); }
 @GetMapping("/models") public ApiResponse<?> models() { return ApiResponse.ok(service.models()); }
 @GetMapping("/training/tasks") public ApiResponse<?> tasks() { return ApiResponse.ok(service.tasks()); }
 @GetMapping("/training/tasks/{id}") public ApiResponse<?> task(@PathVariable long id) { if(id<1) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"任务 ID 必须为正整数"); return ApiResponse.ok(service.tasks().stream().filter(t->t.id()==id).findFirst().orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"训练任务不存在"))); }
 @GetMapping("/users") public ApiResponse<?> users(@RequestParam(defaultValue="") String search) { if(search.length()>50) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"搜索内容不能超过 50 字符"); return ApiResponse.ok(service.users(search.trim())); }
 @GetMapping("/statistics/summary") public ApiResponse<?> statistics() { return ApiResponse.ok(service.statistics()); }
}
