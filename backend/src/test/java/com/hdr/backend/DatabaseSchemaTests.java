package com.hdr.backend;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties="app.db.path=target/schema-test-users.db")
class DatabaseSchemaTests {

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void threeDocumentedTablesExist() {
        List<String> tables = jdbc.queryForList(
                "SELECT name FROM sqlite_master WHERE type = 'table' AND name IN ('sys_user','model','recognition_record')",
                String.class);
        assertThat(tables).containsExactlyInAnyOrder("sys_user", "model", "recognition_record");
    }
}
