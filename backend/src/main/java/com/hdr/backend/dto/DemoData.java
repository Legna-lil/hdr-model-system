package com.hdr.backend.dto;
import java.util.List;
public final class DemoData {
 private DemoData() {}
 public record Model(long id,String name,String version,String trainedAt,double accuracy,boolean active) {}
 public record Parameters(String dataset,String model,int epochs,int batchSize,double learningRate) {}
 public record Task(long id,String name,String status,int progress,Parameters parameters,List<Integer> epochs,List<Double> loss,List<Double> accuracy,List<String> logs) {}
 public record User(long id,String username,String role,String status,String createdAt) {}
 public record Statistics(List<String> dates,List<Integer> recognitionTrend,List<Integer> digitDistribution,List<String> modelNames,List<Integer> modelUsage) {}
 public record Dashboard(int modelCount,long activeModels,int trainingTasks,int recognitions,List<Task> recentTasks,Statistics statistics) {}
}
