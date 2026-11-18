package com.hdr.backend.service;

import com.hdr.backend.repository.ModelRepository;
import java.io.IOException;
import java.nio.file.*;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

@Service
public class ModelDeletionService {
    private static final String MARKER = ".model-deleted";
    private static final List<String> WEIGHTS = List.of("best_model.pth", "final_model.pth", "checkpoints/best.pth", "checkpoints/last.pth");
    private final Path root;
    private final ModelRepository models;
    private final ObjectMapper json = new ObjectMapper();

    public ModelDeletionService(@Value("${model-service.training-root}") String root, ModelRepository models) {
        this.root = Path.of(root).toAbsolutePath().normalize();
        this.models = models;
    }

    public void delete(String id) {
        if (ModelRepository.BUILTIN_MODEL_ID.equals(id))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "不能删除系统默认回退模型");
        if (!id.matches("model-train_[0-9a-f]{32}"))
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "在线训练模型不存在");
        Path run = root.resolve(id.substring("model-".length()));
        try {
            Path state = run.resolve("state.json");
            if (!Files.isRegularFile(state, LinkOption.NOFOLLOW_LINKS))
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "在线训练模型不存在");
            if (!run.toRealPath().equals(root.toRealPath().resolve(run.getFileName())))
                throw new IOException("训练目录超出允许范围");
            try (var input = Files.newInputStream(state)) {
                if (!"SUCCEEDED".equals(json.readTree(input).path("status").asText()))
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "只允许删除已成功训练的模型");
            }
            for (String name : WEIGHTS) {
                Path weight = run.resolve(name);
                Path parent = weight.getParent();
                if (Files.exists(weight, LinkOption.NOFOLLOW_LINKS)
                        && (!parent.toRealPath().equals(run.toRealPath().resolve(run.relativize(parent)))
                            || !Files.isRegularFile(weight, LinkOption.NOFOLLOW_LINKS)))
                    throw new IOException("模型权重路径不合法");
            }
            // Block fresh model loads before removing files. Keep the marker for retries and restarts.
            try { Files.createFile(run.resolve(MARKER)); }
            catch (FileAlreadyExistsException ignored) { }
            models.revoke(id);
            for (String name : WEIGHTS) Files.deleteIfExists(run.resolve(name));
        } catch (IOException | tools.jackson.core.JacksonException error) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "模型文件删除未完成，请检查训练目录和文件占用后重试", error);
        }
    }
}
