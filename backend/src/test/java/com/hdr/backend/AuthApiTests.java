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
        properties = {"app.db.path=target/auth-test-users.db", "app.jwt.secret=auth-test-only-signing-key-not-for-app-use"})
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

    private HttpResponse<String> authorizedGet(String path, String token) throws Exception {
        return HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Authorization", "Bearer " + token).build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> changePassword(String token, String body) throws Exception {
        return HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/auth/password"))
                .header("Content-Type", "application/json").header("Authorization", "Bearer " + token)
                .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> putProfile(String token, String body) throws Exception {
        return HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/auth/profile"))
                .header("Content-Type", "application/json").header("Authorization", "Bearer " + token)
                .PUT(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test void emptyDatabaseGetsDefaultAdministrator() throws Exception {
        Integer admins = jdbc.queryForObject("SELECT COUNT(*) FROM sys_user WHERE role='ADMIN' AND deleted=0", Integer.class);
        assertThat(admins).isGreaterThanOrEqualTo(1);
        String hash = jdbc.queryForObject("SELECT password_hash FROM sys_user WHERE username='admin' AND deleted=0", String.class);
        assertThat(hash).startsWith("$2");
        var login = post("/api/auth/login", "{\"username\":\"admin\",\"password\":\"admin123\"}");
        assertThat(login.statusCode()).isEqualTo(200);
        assertThat(JsonPath.read(login.body(), "$.data.user.role").toString()).isEqualTo("ADMIN");
    }

    @Test void profileNicknameCanBeViewedAndChanged() throws Exception {
        String username = "nick_" + System.nanoTime();
        post("/api/auth/register", "{\"username\":\"" + username + "\",\"password\":\"abc123\"}");
        String token = JsonPath.read(post("/api/auth/login", "{\"username\":\"" + username + "\",\"password\":\"abc123\"}").body(), "$.data.token");
        assertThat(authorizedGet("/api/auth/me", token).body()).contains("\"nickname\":null");
        var changed = putProfile(token, "{\"nickname\":\"新昵称\"}");
        assertThat(changed.statusCode()).isEqualTo(200);
        assertThat(JsonPath.read(changed.body(), "$.data.nickname").toString()).isEqualTo("新昵称");
        assertThat(authorizedGet("/api/auth/me", token).body()).contains("新昵称");
        assertThat(putProfile(token, "{\"nickname\":\"" + "昵".repeat(33) + "\"}").statusCode()).isEqualTo(400);
        assertThat(putProfile(token, "{\"nickname\":\"   \"}").statusCode()).isEqualTo(200);
        assertThat(authorizedGet("/api/auth/me", token).body()).contains("\"nickname\":null");
        assertThat(putProfile("invalid", "{\"nickname\":\"x\"}").statusCode()).isEqualTo(401);
    }

    @Test void changesOwnPasswordPreservesRoleAndInvalidatesOldSessions() throws Exception {
        String username = "profile_" + System.nanoTime();
        String register = "{\"username\":\"" + username + "\",\"password\":\"abc123\"}";
        post("/api/auth/register", register);
        jdbc.update("UPDATE sys_user SET role='ADMIN' WHERE username=?", username);
        String first = JsonPath.read(post("/api/auth/login", register).body(), "$.data.token");
        String second = JsonPath.read(post("/api/auth/login", register).body(), "$.data.token");
        String before = jdbc.queryForObject("SELECT password_hash FROM sys_user WHERE username=?", String.class, username);
        assertThat(changePassword(first, "{\"oldPassword\":\"wrong\",\"newPassword\":\"new-pass-123\"}").statusCode()).isEqualTo(400);
        for (String password : new String[]{"123", "      ", "abc123", "字".repeat(25)}) {
            assertThat(changePassword(first, "{\"oldPassword\":\"abc123\",\"newPassword\":\"" + password + "\"}").statusCode()).isEqualTo(400);
        }
        assertThat(jdbc.queryForObject("SELECT password_hash FROM sys_user WHERE username=?", String.class, username)).isEqualTo(before);
        assertThat(authorizedGet("/api/auth/me", first).statusCode()).isEqualTo(200);
        assertThat(changePassword(first, "{\"oldPassword\":\"abc123\",\"newPassword\":\" new-pass-123 \"}").statusCode()).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT password_hash FROM sys_user WHERE username=?", String.class, username)).startsWith("$2").isNotEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT role FROM sys_user WHERE username=?", String.class, username)).isEqualTo("ADMIN");
        for (String token : new String[]{first, second}) assertThat(authorizedGet("/api/auth/me", token).statusCode()).isEqualTo(401);
        assertThat(post("/api/auth/login", register).statusCode()).isEqualTo(401);
        String login = "{\"username\":\"" + username + "\",\"password\":\" new-pass-123 \"}";
        String token = JsonPath.read(post("/api/auth/login", login).body(), "$.data.token");
        assertThat(authorizedGet("/api/auth/me", token).statusCode()).isEqualTo(200);
        assertThat(changePassword("invalid", "{\"oldPassword\":\"abc123\",\"newPassword\":\"new-pass-123\"}").statusCode()).isEqualTo(401);
    }

    @Test void rejectsBlankPasswordsAndMalformedJson() throws Exception {
        assertThat(post("/api/auth/register", "{\"username\":\"blank_space_test\",\"password\":\"      \"}").statusCode()).isEqualTo(400);
        for (String endpoint : new String[]{"register", "login"}) {
            assertThat(post("/api/auth/" + endpoint, "{").statusCode()).isEqualTo(400);
            assertThat(post("/api/auth/" + endpoint, "").statusCode()).isEqualTo(400);
        }
    }

    @Test void protectsApisAndChecksTokenAndCurrentDatabaseRole() throws Exception {
        String username = "guard_" + System.nanoTime();
        post("/api/auth/register", "{\"username\":\"" + username + "\",\"password\":\"abc123\"}");
        var ok = post("/api/auth/login", "{\"username\":\"" + username + "\",\"password\":\"abc123\"}");
        String token = JsonPath.read(ok.body(), "$.data.token");
        assertThat(get("/api/users").statusCode()).isEqualTo(401);
        assertThat(get("/api/statistics/summary").statusCode()).isEqualTo(401);
        assertThat(get("/api/health").statusCode()).isEqualTo(200);
        assertThat(authorizedGet("/api/auth/me", token).body()).contains(username).doesNotContain("password_hash", "passwordHash");
        assertThat(authorizedGet("/api/auth/me", "invalid").statusCode()).isEqualTo(401);
        assertThat(authorizedGet("/api/users", token).statusCode()).isEqualTo(403);
        assertThat(authorizedGet("/api/users;view=all", token).statusCode()).isEqualTo(403);
        jdbc.update("UPDATE sys_user SET role='ADMIN' WHERE username=?", username);
        assertThat(authorizedGet("/api/users", token).statusCode()).isEqualTo(200);
        jdbc.update("UPDATE sys_user SET status=0 WHERE username=?", username);
        assertThat(authorizedGet("/api/auth/me", token).statusCode()).isEqualTo(401);
    }

    @Test void preservesNonblankPasswordSpacesAndRejectsOversizeUtf8Passwords() throws Exception {
        String username = "spaces_" + System.nanoTime();
        String body = "{\"username\":\"" + username + "\",\"password\":\"  abc123 \"}";
        assertThat(post("/api/auth/register", body).statusCode()).isEqualTo(200);
        assertThat(post("/api/auth/login", body).statusCode()).isEqualTo(200);
        assertThat(post("/api/auth/login", "{\"username\":\"" + username + "\",\"password\":\"abc123\"}").statusCode()).isEqualTo(401);
        assertThat(post("/api/auth/register", "{\"username\":\"utf8_" + System.nanoTime() + "\",\"password\":\"" + "字".repeat(25) + "\"}").statusCode()).isEqualTo(400);
    }

    @Test void expiredForgedAndDeletedUserTokensAreRejected() throws Exception {
        String username = "expiry_" + System.nanoTime();
        post("/api/auth/register", "{\"username\":\"" + username + "\",\"password\":\"abc123\"}");
        long uid = jdbc.queryForObject("SELECT id FROM sys_user WHERE username=?", Long.class, username);
        for (String token : new String[]{
                JWT.create().withIssuer("hdr-console").withSubject(username).withClaim("uid", uid).withExpiresAt(Instant.now().minusSeconds(60)).sign(Algorithm.HMAC256(secret)),
                JWT.create().withIssuer("hdr-console").withSubject(username).withClaim("uid", uid).withExpiresAt(Instant.now().plusSeconds(60)).sign(Algorithm.HMAC256("wrong-signing-key")),
                JWT.create().withIssuer("hdr-console").withSubject(username).withClaim("uid", uid).sign(Algorithm.HMAC256(secret))}) {
            assertThat(authorizedGet("/api/auth/me", token).statusCode()).isEqualTo(401);
        }
        var login = post("/api/auth/login", "{\"username\":\"" + username + "\",\"password\":\"abc123\"}");
        String token = JsonPath.read(login.body(), "$.data.token");
        jdbc.update("UPDATE sys_user SET deleted=1 WHERE username=?", username);
        assertThat(authorizedGet("/api/auth/me", token).statusCode()).isEqualTo(401);
    }

    @Test
    void registerCreatesUserWithHashedPassword() throws Exception {
        String username = "it_" + System.nanoTime();
        var response = post("/api/auth/register", "{\"username\":\"" + username + "\",\"password\":\"abc123\",\"nickname\":\"测试用户\"}");
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("\"code\":200");
        var login = post("/api/auth/login", "{\"username\":\"" + username + "\",\"password\":\"abc123\"}");
        assertThat(authorizedGet("/api/auth/me", JsonPath.read(login.body(), "$.data.token")).body()).contains(username);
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
