package com.hdr.backend.repository;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.web.server.ResponseStatusException;

@Repository
public class ModelRepository {

    public static final String BUILTIN_MODEL_ID = "lenet-mnist-001";

    private final JdbcTemplate jdbc;

    public ModelRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void ensureBuiltInModel() {
        jdbc.update("INSERT OR IGNORE INTO model (name, version, architecture, dataset_id, status, weights_path, created_by) "
                        + "VALUES ('LeNet', ?, 'LeNet', 'MNIST', 'PUBLISHED', 'runs/lenet_mnist/best_model.pth', NULL)",
                BUILTIN_MODEL_ID);
    }

    public long resolveModelId(String version) {
        ensureBuiltInModel();
        Long id = jdbc.queryForObject("SELECT id FROM model WHERE version = ?", Long.class, version);
        if (id == null)
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "识别模型未登记，无法记录历史");
        return id;
    }
}
