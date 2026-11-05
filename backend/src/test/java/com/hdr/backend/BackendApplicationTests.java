package com.hdr.backend;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties="app.db.path=target/context-test-users.db")
class BackendApplicationTests {

    @Test
    void contextLoads() {
    }

}
