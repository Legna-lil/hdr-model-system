-- 依据 docs/database-and-api-design.md 的表设计，SQLite 等价 DDL。
-- 与 MySQL 版的差异：BIGINT UNSIGNED -> INTEGER、TINYINT -> INTEGER、
-- DECIMAL -> NUMERIC、JSON -> TEXT、AUTO_INCREMENT -> AUTOINCREMENT；
-- updated_at 的 ON UPDATE 行为 SQLite 不支持，后续写接口在应用层维护。

-- 清理旧版演示 users 表（仅迁移用，幂等）
DROP TABLE IF EXISTS users;

CREATE TABLE IF NOT EXISTS sys_user (
    id                   INTEGER PRIMARY KEY AUTOINCREMENT,
    username             VARCHAR(32) NOT NULL,
    password_hash        VARCHAR(100) NOT NULL,
    nickname             VARCHAR(32) NULL,
    role                 VARCHAR(16) NOT NULL DEFAULT 'USER',
    status               INTEGER NOT NULL DEFAULT 1,
    active_model_id      INTEGER NULL,
    active_model_version INTEGER NOT NULL DEFAULT 0,
    last_login_at        DATETIME NULL,
    created_at           DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at           DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted              INTEGER NOT NULL DEFAULT 0,
    CONSTRAINT uk_username UNIQUE (username),
    CONSTRAINT fk_user_active_model FOREIGN KEY (active_model_id) REFERENCES model (id)
);

CREATE TABLE IF NOT EXISTS model (
    id            INTEGER PRIMARY KEY AUTOINCREMENT,
    name          VARCHAR(64) NOT NULL,
    version       VARCHAR(32) NOT NULL,
    architecture  VARCHAR(32) NOT NULL,
    dataset_id    VARCHAR(32) NOT NULL,
    status        VARCHAR(16) NOT NULL DEFAULT 'DRAFT',
    weights_path  VARCHAR(255) NULL,
    checksum      VARCHAR(64) NULL,
    created_by    INTEGER NULL,
    created_at    DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at    DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted       INTEGER NOT NULL DEFAULT 0,
    CONSTRAINT uk_model_version UNIQUE (name, version),
    CONSTRAINT fk_model_creator FOREIGN KEY (created_by) REFERENCES sys_user (id)
);

CREATE TABLE IF NOT EXISTS recognition_record (
    id              INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id         INTEGER NULL,
    model_id        INTEGER NOT NULL,
    client_type     VARCHAR(16) NOT NULL,
    predicted_digit INTEGER NULL,
    predicted_text  TEXT NULL,
    confidence      NUMERIC NULL,
    probabilities   TEXT NULL,
    latency_ms      INTEGER NOT NULL,
    success         INTEGER NOT NULL DEFAULT 1,
    error_code      VARCHAR(32) NULL,
    verified        INTEGER NULL,
    verified_at     DATETIME NULL,
    created_at      DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_rec_user FOREIGN KEY (user_id) REFERENCES sys_user (id),
    CONSTRAINT fk_rec_model FOREIGN KEY (model_id) REFERENCES model (id)
);

CREATE INDEX IF NOT EXISTS idx_user_time ON recognition_record (user_id, created_at);
CREATE INDEX IF NOT EXISTS idx_model_time ON recognition_record (model_id, created_at);
