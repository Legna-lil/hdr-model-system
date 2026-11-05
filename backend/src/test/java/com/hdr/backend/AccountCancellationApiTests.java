package com.hdr.backend;

import com.hdr.backend.dto.AuthData.LoginRequest;
import com.hdr.backend.dto.AuthData.RegisterRequest;
import com.hdr.backend.service.AuthService;
import com.hdr.backend.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import java.net.URI;
import java.net.http.*;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"app.db.path=target/cancellation-test-users.db", "app.jwt.secret=cancellation-isolated-test-signing-key"})
class AccountCancellationApiTests {
    @Value("${local.server.port}") int port;
    @Autowired AuthService auth;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserRepository users;
    record Account(long id, String name, String token) {}

    private Account account(boolean admin) {
        String name = "cancel_" + System.nanoTime();
        var user = auth.register(new RegisterRequest(name, "fixture-password", "保留历史归属"));
        if (admin) jdbc.update("UPDATE sys_user SET role='ADMIN' WHERE id=?", user.id());
        return new Account(user.id(), name, auth.login(new LoginRequest(name, "fixture-password")).token());
    }
    private HttpResponse<String> send(String method, String path, String token, String body) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path));
        if (token != null) request.header("Authorization", "Bearer " + token);
        if (body != null) request.header("Content-Type", "application/json");
        return HttpClient.newHttpClient().send(request.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
    }
    private int count(Account user) {
        return jdbc.queryForObject("SELECT count(*) FROM sys_user WHERE id=?", Integer.class, user.id());
    }

    @Test void selfCancellationRequiresCurrentPasswordAndInvalidatesEverySession() throws Exception {
        var user = account(false);
        String second = auth.login(new LoginRequest(user.name(), "fixture-password")).token();
        var unaffected = account(false);
        assertThat(send("POST", "/api/auth/deactivate", null, "{\"password\":\"fixture-password\"}").statusCode()).isEqualTo(401);
        for (String body : new String[]{"{}", "{\"password\":\"wrong\"}", "{\"password\":\"   \"}"}) {
            assertThat(send("POST", "/api/auth/deactivate", user.token(), body).statusCode()).isEqualTo(400);
            assertThat(count(user)).isEqualTo(1);
        }
        // Client-supplied identity must never decide which account is cancelled.
        assertThat(send("POST", "/api/auth/deactivate", user.token(), "{\"password\":\"fixture-password\",\"userId\":" + unaffected.id() + "}").statusCode()).isEqualTo(200);
        assertThat(count(user)).isZero();
        for (String token : new String[]{user.token(), second}) {
            assertThat(send("GET", "/api/auth/me", token, null).statusCode()).isEqualTo(401);
            assertThat(send("POST", "/api/auth/deactivate", token, "{\"password\":\"fixture-password\"}").statusCode()).isEqualTo(401);
        }
        assertThat(send("POST", "/api/auth/login", null, "{\"username\":\"" + user.name() + "\",\"password\":\"fixture-password\"}").statusCode()).isEqualTo(401);
        assertThat(send("POST", "/api/auth/register", null, "{\"username\":\"" + user.name() + "\",\"password\":\"fixture-password\"}").statusCode()).isEqualTo(200);
        var replacement = auth.login(new LoginRequest(user.name(), "fixture-password"));
        assertThat(replacement.user().id()).isGreaterThan(user.id());
        assertThat(replacement.user().role()).isEqualTo("USER");
        assertThat(send("GET", "/api/auth/me", user.token(), null).statusCode()).isEqualTo(401);
        assertThat(count(unaffected)).isEqualTo(1);
        assertThat(send("GET", "/api/auth/me", unaffected.token(), null).statusCode()).isEqualTo(200);
    }

    @Test void onlyAdminsCancelOrdinaryUsersAndAdminAccountsAreProtected() throws Exception {
        var admin = account(true);
        var otherAdmin = account(true);
        var target = account(false);
        var normal = account(false);
        String path = "/api/users/" + target.id();
        assertThat(send("DELETE", path, null, null).statusCode()).isEqualTo(401);
        assertThat(send("DELETE", path, normal.token(), null).statusCode()).isEqualTo(403);
        assertThat(send("DELETE", "/api/users/" + otherAdmin.id(), admin.token(), null).statusCode()).isEqualTo(403);
        assertThat(send("DELETE", "/api/users/" + admin.id(), admin.token(), null).statusCode()).isEqualTo(403);
        assertThat(count(admin)).isEqualTo(1);
        assertThat(count(otherAdmin)).isEqualTo(1);
        assertThat(send("DELETE", "/api/users/0", admin.token(), null).statusCode()).isEqualTo(400);
        assertThat(send("DELETE", "/api/users/9223372036854775807", admin.token(), null).statusCode()).isEqualTo(404);
        assertThat(send("DELETE", path, admin.token(), null).statusCode()).isEqualTo(200);
        assertThat(count(target)).isZero();
        assertThat(send("GET", "/api/auth/me", target.token(), null).statusCode()).isEqualTo(401);
        assertThat(send("GET", "/api/users?search=" + target.name(), admin.token(), null).body()).contains("\"data\":[]");
        var replacement = auth.register(new RegisterRequest(target.name(), "fixture-password", null));
        assertThat(replacement.id()).isGreaterThan(target.id());
        assertThat(replacement.role()).isEqualTo("USER");
        assertThat(send("DELETE", path, admin.token(), null).statusCode()).isEqualTo(404);
        assertThat(count(normal)).isEqualTo(1);
    }

    @Test void administratorsMayCancelThemselvesThroughTheSelfServiceEndpoint() throws Exception {
        var admin = account(true);
        assertThat(send("POST", "/api/auth/deactivate", admin.token(), "{\"password\":\"fixture-password\"}").statusCode()).isEqualTo(200);
        assertThat(count(admin)).isZero();
        assertThat(send("GET", "/api/users", admin.token(), null).statusCode()).isEqualTo(401);
        var replacement = auth.register(new RegisterRequest(admin.name(), "fixture-password", null));
        assertThat(replacement.id()).isGreaterThan(admin.id());
        assertThat(replacement.role()).isEqualTo("USER");
        assertThat(send("GET", "/api/users", admin.token(), null).statusCode()).isEqualTo(401);
    }

    @Test void cancellationPreservesHistoryAndReregistrationDoesNotInheritIt() throws Exception {
        for (boolean byAdmin : new boolean[]{false, true}) {
            var user = account(false);
            var admin = account(true);
            String name = "history_" + user.id();
            jdbc.update("INSERT INTO model(name,version,architecture,dataset_id,created_by) VALUES(?,'1','LENET','MNIST',?)", name, user.id());
            long modelId = jdbc.queryForObject("SELECT id FROM model WHERE name=?", Long.class, name);
            jdbc.update("UPDATE sys_user SET active_model_id=? WHERE id=?", modelId, admin.id());
            jdbc.update("INSERT INTO recognition_record(user_id,model_id,client_type,predicted_digit,confidence,latency_ms) VALUES(?,?,'WEB',7,0.9,0)", user.id(), modelId);
            assertThat(users.deactivateSelf(user.id(), "stale-hash")).isFalse();
            assertThat(jdbc.queryForObject("SELECT created_by FROM model WHERE id=?", Long.class, modelId)).isEqualTo(user.id());
            var response = byAdmin ? send("DELETE", "/api/users/" + user.id(), admin.token(), null)
                    : send("POST", "/api/auth/deactivate", user.token(), "{\"password\":\"fixture-password\"}");
            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(count(user)).isZero();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM model WHERE id=? AND created_by IS NULL", Integer.class, modelId)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM recognition_record WHERE model_id=? AND user_id IS NULL", Integer.class, modelId)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT active_model_id FROM sys_user WHERE id=?", Long.class, admin.id())).isEqualTo(modelId);
            assertThat(jdbc.queryForList("PRAGMA foreign_key_check")).isEmpty();
            var replacement = auth.register(new RegisterRequest(user.name(), "fixture-password", null));
            assertThat(replacement.id()).isGreaterThan(user.id());
            assertThat(jdbc.queryForObject("SELECT count(*) FROM model WHERE created_by=?", Integer.class, replacement.id())).isZero();
            assertThat(send("GET", "/api/auth/me", user.token(), null).statusCode()).isEqualTo(401);
        }
    }
}
