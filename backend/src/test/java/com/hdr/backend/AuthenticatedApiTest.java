package com.hdr.backend;

import com.hdr.backend.dto.AuthData.LoginRequest;
import com.hdr.backend.dto.AuthData.RegisterRequest;
import com.hdr.backend.service.AuthService;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/** Real authentication for existing API regression tests; never disable the interceptor. */
abstract class AuthenticatedApiTest {
    @Autowired AuthService auth;
    @Autowired JdbcTemplate jdbc;
    String token;

    @BeforeEach void signInForApiRegression() {
        String username = "regression_" + System.nanoTime();
        auth.register(new RegisterRequest(username, "fixture-password", null));
        jdbc.update("UPDATE sys_user SET role='ADMIN' WHERE username=?", username);
        token = auth.login(new LoginRequest(username, "fixture-password")).token();
    }
}
