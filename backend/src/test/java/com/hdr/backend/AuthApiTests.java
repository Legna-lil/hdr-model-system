package com.hdr.backend;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "app.db.path=target/auth-test-users.db")
class AuthApiTests {

    @Value("${local.server.port}") int port;
    @Value("${app.jwt.secret}") String secret;
    @Autowired JdbcTemplate jdbc;

    private HttpResponse<String> post(String path, String json) throws Exception {
        return HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json)).build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> get(String path) throws Exception {
        return HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void registerCreatesUserWithHashedPassword() throws Exception {
        String username = "it_" + System.nanoTime();
        var response = post("/api/auth/register", "{\"username\":\"" + username + "\",\"password\":\"abc123\",\"nickname\":\"测试用户\"}");
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("\"code\":200");
        assertThat(get("/api/users?search=" + username).body()).contains(username);
        String hash = jdbc.queryForObject("SELECT password_hash FROM sys_user WHERE username = ?", String.class, username);
        assertThat(hash).startsWith("$2").isNotEqualTo("abc123");
        assertThat(jdbc.queryForObject("SELECT role FROM sys_user WHERE username = ?", String.class, username)).isEqualTo("USER");
    }

    @Test
    void registerRejectsInvalidInput() throws Exception {
        assertThat(post("/api/auth/register", "{\"username\":\"ab\",\"password\":\"abc123\"}").statusCode()).isEqualTo(400);
        assertThat(post("/api/auth/register", "{\"username\":\"a-bc\",\"password\":\"abc123\"}").statusCode()).isEqualTo(400);
        assertThat(post("/api/auth/register", "{\"username\":\"valid_user_1\",\"password\":\"123\"}").statusCode()).isEqualTo(400);
        String longNickname = "昵".repeat(40);
        assertThat(post("/api/auth/register", "{\"username\":\"valid_user_2\",\"password\":\"abc123\",\"nickname\":\"" + longNickname + "\"}").statusCode()).isEqualTo(400);
    }

    @Test
    void registerRejectsDuplicateUsername() throws Exception {
        String username = "dup_" + System.nanoTime();
        String body = "{\"username\":\"" + username + "\",\"password\":\"abc123\"}";
        assertThat(post("/api/auth/register", body).statusCode()).isEqualTo(200);
        assertThat(post("/api/auth/register", body).statusCode()).isEqualTo(409);
    }

    @Test
    void loginIssuesSignedJwtAndRejectsBadCredentials() throws Exception {
        String username = "lg_" + System.nanoTime();
        post("/api/auth/register", "{\"username\":\"" + username + "\",\"password\":\"abc123\"}");
        var ok = post("/api/auth/login", "{\"username\":\"" + username + "\",\"password\":\"abc123\"}");
        assertThat(ok.statusCode()).isEqualTo(200);
        String token = JsonPath.read(ok.body(), "$.data.token");
        assertThat(token).isNotBlank();
        var decoded = JWT.require(Algorithm.HMAC256(secret)).build().verify(token);
        assertThat(decoded.getSubject()).isEqualTo(username);
        assertThat(decoded.getClaim("role").asString()).isEqualTo("USER");
        assertThat(decoded.getExpiresAt().toInstant()).isAfter(Instant.now());
        assertThat(post("/api/auth/login", "{\"username\":\"" + username + "\",\"password\":\"wrong-pass\"}").statusCode()).isEqualTo(401);
        assertThat(post("/api/auth/login", "{\"username\":\"nobody_" + System.nanoTime() + "\",\"password\":\"abc123\"}").statusCode()).isEqualTo(401);
    }

    @Test
    void disabledUserCannotLogin() throws Exception {
        String username = "off_" + System.nanoTime();
        post("/api/auth/register", "{\"username\":\"" + username + "\",\"password\":\"abc123\"}");
        jdbc.update("UPDATE sys_user SET status = 0 WHERE username = ?", username);
        assertThat(post("/api/auth/login", "{\"username\":\"" + username + "\",\"password\":\"abc123\"}").statusCode()).isEqualTo(403);
    }
}
