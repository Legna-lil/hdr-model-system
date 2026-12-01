package com.hdr.backend.controller;
import com.hdr.backend.common.ApiResponse;
import com.hdr.backend.dto.AuthData.AuthUserInfo;
import com.hdr.backend.repository.UserRepository;
import com.hdr.backend.service.StatisticsService;
import com.hdr.backend.service.ExperimentService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.lang.management.ManagementFactory;
@RestController
@RequestMapping("/api")
public class ManagementController {
 private final StatisticsService statistics;
 private final ExperimentService experiments;
 private final UserRepository users;
 public ManagementController(StatisticsService statistics, ExperimentService experiments, UserRepository users) { this.statistics=statistics; this.experiments=experiments; this.users=users; }
 private ApiResponse<?> real(Object data) { return new ApiResponse<>(200,"真实历史实验数据",false,data); }
 @GetMapping("/health") public ApiResponse<?> health() { return new ApiResponse<>(200,"服务正常",false,Map.of("status","UP","stage","week-1")); }
 @GetMapping("/system/resources") public ApiResponse<?> resources(@RequestAttribute("authUser") AuthUserInfo user) {
  var bean=ManagementFactory.getOperatingSystemMXBean();
  Double cpu=null; Long total=null, free=null;
  try {
   var os=(com.sun.management.OperatingSystemMXBean)bean;
   double load=os.getCpuLoad();
   if(load>=0) cpu=load;
   long totalMemory=os.getTotalMemorySize(), freeMemory=os.getFreeMemorySize();
   if(totalMemory>0) { total=totalMemory; free=freeMemory; }
  } catch (RuntimeException ignored) { /* The platform bean is optional; the UI shows 不可用. */ }
  Map<String,Object> data=new LinkedHashMap<>();
  data.put("cpuUsage",cpu);
  data.put("memoryUsedBytes",total==null?null:Math.max(0,total-free));
  data.put("memoryTotalBytes",total);
  data.put("memoryUsage",total==null||total==0?null:(double)(total-free)/total);
  data.put("capturedAt",java.time.Instant.now().toString());
  return new ApiResponse<>(200,"服务器资源",false,data);
 }
 @GetMapping("/dashboard/summary") public ApiResponse<?> dashboard(@RequestAttribute("authUser") AuthUserInfo user) {
  var overview=experiments.dashboard(user);
  var stats=statistics.summary(user.id(),"ADMIN".equals(user.role()));
  long recognitionTotal=stats.successCount()+stats.failureCount();
  long verifiedTotal=stats.verifiedCorrect()+stats.verifiedIncorrect();
  Map<String,Object> data=new LinkedHashMap<>();
  data.put("modelCount",overview.modelCount());
  data.put("activeModels",overview.activeModels());
  data.put("trainingTasks",overview.trainingTasks());
  data.put("bestAccuracy",overview.bestAccuracy());
  data.put("bestEpoch",overview.bestEpoch());
  data.put("recentTasks",overview.recentTasks());
  data.put("recognitionTotal",recognitionTotal);
  data.put("successCount",stats.successCount());
  data.put("failureCount",stats.failureCount());
  data.put("successRate",recognitionTotal==0?null:(double)stats.successCount()/recognitionTotal);
  data.put("lowConfidenceCount",stats.lowConfidenceCount());
  data.put("verifiedCorrect",stats.verifiedCorrect());
  data.put("verifiedIncorrect",stats.verifiedIncorrect());
  data.put("verifiedRate",verifiedTotal==0?null:(double)stats.verifiedCorrect()/verifiedTotal);
  return real(data);
 }
 @GetMapping("/models") public ApiResponse<?> models(@RequestAttribute("authUser") AuthUserInfo user) { return real(experiments.models(user)); }
 @GetMapping("/training/tasks") public ApiResponse<?> tasks(@RequestAttribute("authUser") AuthUserInfo user) { return real(experiments.tasks(user)); }
 @GetMapping("/training/options") public ApiResponse<?> trainingOptions(@RequestAttribute("authUser") AuthUserInfo user) { return new ApiResponse<>(200,"真实训练配置选项",false,experiments.trainingOptions(user)); }
 @GetMapping("/training/tasks/{id}") public ApiResponse<?> task(@PathVariable String id,@RequestAttribute("authUser") AuthUserInfo user) { return real(experiments.task(id,user)); }
 @GetMapping("/users") public ApiResponse<?> users(@RequestParam(defaultValue="") String search) { if(search.length()>50) throw new ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST,"搜索内容不能超过 50 字符"); return new ApiResponse<>(200,"真实用户数据",false,users.findAll(search.trim())); }
 @GetMapping("/statistics/summary") public ApiResponse<?> statistics(@RequestAttribute("authUser") AuthUserInfo user,@RequestParam(defaultValue="self") String scope) {
  if(!scope.equals("self")&&!scope.equals("all")) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"scope 必须为 self 或 all");
  boolean all=scope.equals("all");
  if(all&&!"ADMIN".equals(user.role())) throw new ResponseStatusException(HttpStatus.FORBIDDEN,"仅管理员可查看全量统计");
  return new ApiResponse<>(200,all?"全部用户真实识别统计":"当前账号真实识别统计",false,statistics.summary(user.id(),all));
 }
}
