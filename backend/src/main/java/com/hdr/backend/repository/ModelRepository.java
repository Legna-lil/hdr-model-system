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

    public String current(long userId) {
        return jdbc.queryForObject("SELECT coalesce(m.version, ?) FROM sys_user u LEFT JOIN model m ON m.id=u.active_model_id AND m.deleted=0 WHERE u.id=?",
                String.class, BUILTIN_MODEL_ID, userId);
    }

    @org.springframework.transaction.annotation.Transactional
    public void revoke(String version) {
        jdbc.update("UPDATE model SET deleted=1, status='DELETED', weights_path=NULL, updated_at=CURRENT_TIMESTAMP WHERE version=?", version);
        jdbc.update("UPDATE sys_user SET active_model_id=NULL, active_model_version=active_model_version+1, updated_at=CURRENT_TIMESTAMP "
                + "WHERE active_model_id IN (SELECT id FROM model WHERE version=?)", version);
    }

    @org.springframework.transaction.annotation.Transactional
    public void select(long userId, com.hdr.backend.dto.ExperimentData.Model model) {
        ensureBuiltInModel();
        if (!BUILTIN_MODEL_ID.equals(model.id())) {
            if (model.datasetId() == null || model.datasetId().isBlank())
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "模型目录缺少数据集标识");
            jdbc.update("INSERT INTO model(name,version,architecture,dataset_id,status,created_by) VALUES(?,?,?,?,'PUBLISHED',?) "
                            + "ON CONFLICT(name,version) DO UPDATE SET dataset_id=excluded.dataset_id",
                    model.id(), model.id(), model.architecture(), model.datasetId(), model.ownerId());
        }
        long id = resolveModelId(model.id());
        if (jdbc.update("UPDATE sys_user SET active_model_id=?, active_model_version=active_model_version+1 WHERE id=? AND deleted=0 "
                + "AND EXISTS (SELECT 1 FROM model WHERE id=? AND deleted=0)", id, userId, id) != 1)
            throw new ResponseStatusException(HttpStatus.CONFLICT, "账号或目标模型已失效");
    }
}
