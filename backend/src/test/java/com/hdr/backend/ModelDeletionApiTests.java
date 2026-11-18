package com.hdr.backend;

import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"app.db.path=target/model-deletion-tests.db", "model-service.training-root=target/model-deletion-runs"})
class ModelDeletionApiTests extends AuthenticatedApiTest {
    @Value("${local.server.port}") int port;

    @Test void adminDeletesWeightsAndUnbindsEveryAccountWhilePreservingHistory() throws Exception {
        var other = auth.register(new com.hdr.backend.dto.AuthData.RegisterRequest("delete_model_" + System.nanoTime(), "fixture-password", null));
        var otherToken = auth.login(new com.hdr.backend.dto.AuthData.LoginRequest(other.username(), "fixture-password")).token();
        long adminId = auth.authenticate("Bearer " + token).id();
        String runId = "train_" + UUID.randomUUID().toString().replace("-", "");
        String modelId = "model-" + runId;
        Path run = Path.of("target", "model-deletion-runs", runId);
        Files.createDirectories(run.resolve("checkpoints"));
        Files.writeString(run.resolve("state.json"), "{\"status\":\"RUNNING\"}");
        var weights = java.util.List.of("best_model.pth", "final_model.pth", "checkpoints/best.pth", "checkpoints/last.pth");
        for (String name : weights) Files.writeString(run.resolve(name), "fixture");
        jdbc.update("INSERT INTO model(name,version,architecture,dataset_id) VALUES(?,?,'lenet','mnist')", modelId, modelId);
        long id = jdbc.queryForObject("SELECT id FROM model WHERE version=?", Long.class, modelId);
        jdbc.update("UPDATE sys_user SET active_model_id=? WHERE id IN (?,?)", id, adminId, other.id());
        jdbc.update("INSERT INTO recognition_record(user_id, model_id, client_type, latency_ms) VALUES(?,?,'WEB',1)", other.id(), id);

        assertThat(delete(modelId, null)).isEqualTo(401);
        assertThat(delete(modelId, otherToken)).isEqualTo(403);
        assertThat(delete("lenet-mnist-001", token)).isEqualTo(409);
        assertThat(delete(modelId, token)).isEqualTo(409);
        assertThat(run.resolve("best_model.pth")).exists();
        Files.writeString(run.resolve("state.json"), "{\"status\":\"SUCCEEDED\"}");
        assertThat(delete(modelId, token)).isEqualTo(200);
        assertThat(delete(modelId, token)).isEqualTo(200);
        for (String name : weights) assertThat(run.resolve(name)).doesNotExist();
        assertThat(run.resolve("state.json")).exists();
        assertThat(run.resolve(".model-deleted")).exists();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sys_user WHERE active_model_id=?", Integer.class, id)).isZero();
        assertThat(jdbc.queryForObject("SELECT deleted FROM model WHERE id=?", Integer.class, id)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM recognition_record WHERE model_id=?", Integer.class, id)).isEqualTo(1);
    }

    private int delete(String id, String bearer) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/models/" + id)).DELETE();
        if (bearer != null) request.header("Authorization", "Bearer " + bearer);
        return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.discarding()).statusCode();
    }
}
