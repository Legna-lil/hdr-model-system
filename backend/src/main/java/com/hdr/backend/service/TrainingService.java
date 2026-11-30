package com.hdr.backend.service;

import com.hdr.backend.dto.TrainingData.*;
import com.hdr.backend.dto.AuthData.AuthUserInfo;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.*;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Service
public class TrainingService {
    private final RestClient client;
    private final RestClient datasetClient;
    private final ExperimentService experiments;
    public TrainingService(@Value("${model-service.base-url}") String baseUrl,
                           @Value("${model-service.connect-timeout-ms:2000}") int connectTimeout,
                           @Value("${model-service.read-timeout-ms:10000}") int readTimeout,
                           ExperimentService experiments) {
        this.experiments = experiments;
        var http=HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofMillis(connectTimeout)).build();
        var factory=new JdkClientHttpRequestFactory(http); factory.setReadTimeout(Duration.ofMillis(readTimeout));
        client=RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
        var datasetFactory = new JdkClientHttpRequestFactory(http);
        datasetFactory.setReadTimeout(Duration.ofSeconds(90));
        datasetClient = client.mutate().requestFactory(datasetFactory).build();
    }
    private <T> T execute(Supplier<T> action) {
        try {
            T result=action.get();
            if(result==null) throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"Python 训练接口返回空响应");
            return result;
        } catch(RestClientResponseException error) {
            int status=error.getStatusCode().value();
            if(status==400 || status==422 || status==404 || status==409) {
                String message="训练参数或任务状态不合法";
                try { var body=error.getResponseBodyAs(Map.class); if(body!=null && body.get("detail") instanceof String detail) message=detail; }
                catch(RestClientException ignored) { /* Keep the bounded generic message. */ }
                throw new ResponseStatusException(HttpStatus.valueOf(status==422?400:status),message);
            }
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"Python 训练服务处理失败，请检查模型服务日志");
        } catch(ResourceAccessException error) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"无法连接 Python 训练服务或请求超时；提交结果不确定时请先刷新任务列表");
        } catch(RestClientException error) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"Python 训练任务响应格式错误");
        }
    }
    private void identifier(String id) {
        if(!id.matches("train_[0-9a-f]{32}")) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"训练任务 ID 不合法");
    }
    private void authorize(Job job, AuthUserInfo user) {
        if(!"ADMIN".equals(user.role()) && !Objects.equals(job.ownerId(),user.id()))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,"只能操作自己的训练任务");
    }
    public List<Job> list(AuthUserInfo user) {
        return Arrays.stream(execute(()->client.get().uri("/training/jobs").retrieve().body(Job[].class)))
            .filter(job->"ADMIN".equals(user.role()) || Objects.equals(job.ownerId(),user.id())).toList();
    }
    public Job get(String id,AuthUserInfo user) {
        identifier(id);
        Job job=execute(()->client.get().uri("/training/jobs/"+id).retrieve().body(Job.class));
        authorize(job,user); return job;
    }
    public Job create(Map<String,Object> parameters,AuthUserInfo user) {
        Object base=parameters.get("baseModelId");
        if(base instanceof String text && text.isBlank()) base=null;
        if(base!=null){
            if(!(base instanceof String id))
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"基础模型 ID 不合法");
            boolean visible=experiments.models(user).stream().anyMatch(model->id.equals(model.id()));
            if(!visible) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"基础模型不存在或无权使用");
        }
        Job job=execute(()->client.post().uri("/training/jobs").body(Map.of("parameters",parameters,"ownerId",user.id(),"ownerName",user.username())).retrieve().body(Job.class));
        if(!Objects.equals(job.ownerId(),user.id()) || job.id()==null)
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"Python 返回的任务身份不一致");
        return job;
    }
    public DatasetImport uploadDataset(MultipartFile file, String name, boolean validateOnly, AuthUserInfo user) {
        if (!"ADMIN".equals(user.role()))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "仅管理员可导入自定义数据集");
        if (file.getSize() > 10 * 1024 * 1024)
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "ZIP 文件不能超过 10 MiB");
        if (file.isEmpty() || name.isBlank())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请上传非空 ZIP 并填写数据集名称");

        var headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType("application/zip"));
        headers.setContentDispositionFormData("file", "dataset.zip");
        var parts = new LinkedMultiValueMap<String, Object>();
        parts.add("file", new HttpEntity<>(file.getResource(), headers));
        parts.add("name", name);
        parts.add("validateOnly", Boolean.toString(validateOnly));
        parts.add("ownerId", Long.toString(user.id()));
        try {
            var result = datasetClient.post().uri("/training/datasets").contentType(MediaType.MULTIPART_FORM_DATA)
                .body(parts).retrieve().body(DatasetImport.class);
            if (result == null)
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Python 数据集接口返回空响应");
            return result;
        } catch (RestClientResponseException error) {
            int code = error.getStatusCode().value();
            if (code == 400 || code == 413 || code == 422) {
                String message = code == 413 ? "ZIP 文件或解压内容超过大小限制" : "ZIP 数据集不符合上传要求";
                try {
                    var body = error.getResponseBodyAs(Map.class);
                    if (body != null && body.get("detail") instanceof String detail && !detail.isBlank() && detail.length() <= 500)
                        message = detail;
                } catch (RestClientException ignored) { /* Keep the generic validation message. */ }
                throw new ResponseStatusException(HttpStatus.valueOf(code == 422 ? 400 : code), message);
            }
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Python 数据集服务处理失败");
        } catch (ResourceAccessException error) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "无法连接 Python 数据集服务或请求超时");
        } catch (RestClientException error) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Python 数据集响应格式错误");
        }
    }
    public Job cancel(String id,AuthUserInfo user) {
        get(id,user);
        return execute(()->client.post().uri("/training/jobs/"+id+"/cancel").retrieve().body(Job.class));
    }
    public Job pause(String id,AuthUserInfo user) {
        get(id,user);
        return execute(()->client.post().uri("/training/jobs/"+id+"/pause").retrieve().body(Job.class));
    }
    public Job resume(String id,AuthUserInfo user) {
        get(id,user);
        return execute(()->client.post().uri("/training/jobs/"+id+"/resume").retrieve().body(Job.class));
    }
    public Map<String,Object> snapshot(String id,String source,AuthUserInfo user) {
        get(id,user);
        if(!"best".equals(source) && !"current".equals(source))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"权重来源必须是 best 或 current");
        return execute(()->client.post().uri("/training/jobs/"+id+"/snapshots").body(Map.of("source",source)).retrieve().body(Map.class));
    }
}
