package com.hdr.backend.service;

import com.hdr.backend.dto.ExperimentData.*;
import com.hdr.backend.dto.TrainingOptions;
import com.hdr.backend.dto.AuthData.AuthUserInfo;
import java.net.http.HttpClient;
import java.net.http.HttpTimeoutException;
import java.net.SocketTimeoutException;
import java.time.Duration;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.*;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ExperimentService {
    private final RestClient client;
    private final com.hdr.backend.repository.ModelRepository selections;
    private final ModelDeletionService deletion;

    public ExperimentService(@Value("${model-service.base-url}") String baseUrl,
                             @Value("${model-service.connect-timeout-ms:2000}") int connectTimeout,
                             @Value("${model-service.read-timeout-ms:10000}") int readTimeout,
                             com.hdr.backend.repository.ModelRepository selections, ModelDeletionService deletion) {
        this.selections = selections;
        this.deletion = deletion;
        var http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofMillis(connectTimeout)).build();
        var factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(Duration.ofMillis(readTimeout));
        client = RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
    }

    private <T> T fetch(String path, Class<T> type) {
        try {
            T result = client.get().uri(path).retrieve().body(type);
            if (result == null) throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Python 实验接口返回空响应");
            return result;
        } catch (RestClientResponseException e) {
            int code = e.getStatusCode().value();
            if (code == 404) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "历史实验不存在");
            if (code == 400 || code == 422) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "实验 ID 不合法");
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Python 实验数据不可用，请检查配置与历史文件");
        } catch (ResourceAccessException e) {
            for (Throwable cause = e; cause != null; cause = cause.getCause()) {
                if (cause instanceof HttpTimeoutException || cause instanceof SocketTimeoutException)
                    throw new ResponseStatusException(HttpStatus.GATEWAY_TIMEOUT, "读取 Python 实验数据超时，请稍后重试");
            }
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "无法连接 Python 服务，请确认 8000 服务已启动");
        } catch (RestClientException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "无法解析 Python 实验接口响应");
        }
    }

    private boolean visible(Long ownerId, AuthUserInfo user) {
        return ownerId == null || "ADMIN".equals(user.role()) || Objects.equals(ownerId,user.id());
    }
    public List<Task> tasks(AuthUserInfo user) { return Arrays.stream(fetch("/experiments", Task[].class))
        .filter(task -> visible(task.ownerId(),user) && (!"online".equals(task.kind()) || task.ownerId()!=null || "ADMIN".equals(user.role()))).toList(); }
    public TrainingOptions trainingOptions(AuthUserInfo user) {
        return fetch("/training/options?ownerId=" + user.id(), TrainingOptions.class);
    }
    public List<Model> models(AuthUserInfo user) {
        String current = selections.current(user.id());
        return Arrays.stream(fetch("/models", Model[].class)).filter(model -> visible(model.ownerId(),user))
            .map(m -> new Model(m.id(),m.name(),m.architecture(),m.version(),m.trainedAt(),m.accuracy(),m.bestEpoch(),m.experimentId(),m.weightType(),m.metricSource(),m.id().equals(current),m.weights(),m.ownerId(),m.datasetId(),m.defaultWeight(),m.snapshot(),m.snapshotSource(),m.jobId())).toList();
    }

    public synchronized void selectModel(String id, AuthUserInfo user) {
        if (!"ADMIN".equals(user.role())) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "仅管理员可以切换模型");
        if (!id.matches("[A-Za-z0-9_-]{1,80}")) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"模型标识不合法");
        Model model = models(user).stream().filter(m -> m.id().equals(id)).findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,"模型不存在或无权使用"));
        Map<?,?> readiness = fetch("/models/" + id + "/ready", Map.class);
        if (!Boolean.TRUE.equals(readiness.get("ready")) || !id.equals(readiness.get("modelId")))
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"模型尚未就绪");
        selections.select(user.id(),model);
    }

    private static final java.util.regex.Pattern SNAPSHOT_MODEL =
        java.util.regex.Pattern.compile("model-(train_[0-9a-f]{32})-(snap\\d+)");

    public synchronized void deleteModel(String id, AuthUserInfo user) {
        if (!"ADMIN".equals(user.role())) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "仅管理员可以删除模型");
        var snapshot = SNAPSHOT_MODEL.matcher(id);
        if (snapshot.matches()) {
            deleteSnapshot(snapshot.group(1), snapshot.group(2), id);
            return;
        }
        deletion.delete(id);
    }

    private void deleteSnapshot(String jobId, String snapshotId, String modelId) {
        try {
            client.delete().uri("/training/jobs/" + jobId + "/snapshots/" + snapshotId).retrieve().body(Map.class);
        } catch (RestClientResponseException error) {
            int code = error.getStatusCode().value();
            if (code == 404) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "权重快照不存在");
            if (code == 409) throw new ResponseStatusException(HttpStatus.CONFLICT, "权重快照暂时不能删除");
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Python 快照删除失败，请检查模型服务日志");
        } catch (ResourceAccessException error) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "无法连接 Python 服务，请确认 8000 服务已启动");
        }
        selections.revoke(modelId);
    }

    public Task task(String id, AuthUserInfo user) {
        // Preserve the original numeric ID 1 as an alias for the existing experiment.
        if (id.matches("[0-9]+")) {
            if (id.equals("0")) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "任务 ID 必须为正整数或实验标识");
            if (!id.equals("1")) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "历史实验不存在");
            id = "lenet_mnist";
        } else if (!id.matches("[A-Za-z][A-Za-z0-9_-]{0,63}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "实验 ID 格式不合法");
        }
        Task task = fetch("/experiments/" + id, Task.class);
        if (!visible(task.ownerId(),user) || ("online".equals(task.kind()) && task.ownerId()==null && !"ADMIN".equals(user.role())))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,"只能访问自己的在线实验");
        return task;
    }

    public Dashboard dashboard(AuthUserInfo user) {
        List<Task> tasks = tasks(user);
        List<Model> models = models(user);
        Task best = tasks.stream().filter(t -> t.bestAccuracy() != null)
            .max(Comparator.comparing(Task::bestAccuracy)).orElse(null);
        return new Dashboard(models.size(), models.stream().filter(Model::active).count(), tasks.size(),
            best == null ? null : best.bestAccuracy(), best == null ? null : best.bestEpoch(), tasks);
    }
}
