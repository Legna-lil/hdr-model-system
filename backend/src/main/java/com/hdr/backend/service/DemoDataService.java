package com.hdr.backend.service;
import com.hdr.backend.dto.DemoData.*;
import org.springframework.stereotype.Service;
import java.util.List;
@Service
public class DemoDataService {
 public List<Model> models() { return List.of(new Model(1,"LeNet 手写数字模型","v1.0","2026-10-25 14:30",98.6,true),new Model(2,"CNN 基线模型","v0.2","2026-10-24 10:15",97.8,false),new Model(3,"MLP 实验模型","v0.1","2026-10-23 09:00",95.2,false)); }
 public List<Task> tasks() { return List.of(new Task(1,"LeNet · MNIST 基准实验","演示已完成",100,new Parameters("MNIST","LeNet",5,64,0.001),List.of(1,2,3,4,5),List.of(0.42,0.23,0.12,0.07,0.04),List.of(87.2,93.4,96.1,97.8,98.6),List.of("[演示] 数据集加载完成","[演示] Epoch 1/5 loss=0.42","[演示] Epoch 5/5 accuracy=98.6%","[演示] 历史任务展示，无真实训练进程")),new Task(2,"CNN · 参数对照实验","演示进行中（静态）",60,new Parameters("MNIST","CNN",5,32,0.001),List.of(1,2,3),List.of(0.56,0.31,0.18),List.of(85.1,91.3,95.8),List.of("[演示] 静态进度 60%，不会自动运行"))); }
 public List<User> users(String search) { return List.of(new User(1,"admin","管理员","正常","2026-10-01"),new User(2,"researcher","研究员","正常","2026-10-10"),new User(3,"student","普通用户","停用","2026-10-15")).stream().filter(u -> u.username().toLowerCase().contains(search.toLowerCase())).toList(); }
 public Statistics statistics() { return new Statistics(List.of("10/22","10/23","10/24","10/25","10/26","10/27","10/28"),List.of(120,186,143,265,230,328,296),List.of(132,189,145,160,138,152,146,180,164,162),List.of("LeNet","CNN","MLP"),List.of(956,432,180)); }
 public Dashboard dashboard() { return new Dashboard(models().size(),models().stream().filter(Model::active).count(),tasks().size(),1568,tasks(),statistics()); }
}
