package com.hdr.backend;

import com.hdr.backend.dto.AuthData.RegisterRequest;
import com.hdr.backend.repository.ModelRepository;
import com.hdr.backend.repository.RecognitionRecordRepository;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "app.db.path=target/recognition-history-users.db")
class RecognitionRecordApiTests extends AuthenticatedApiTest {

    @Value("${local.server.port}") int port;
    @Autowired ModelRepository models;
    @Autowired RecognitionRecordRepository records;

    private HttpResponse<String> get(String path, String token) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
        if (token != null) builder.header("Authorization", "Bearer " + token);
        return HttpClient.newHttpClient().send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void builtInModelIsRegisteredExactlyOnce() {
        models.ensureBuiltInModel();
        models.ensureBuiltInModel();
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM model WHERE name = 'LeNet' AND version = 'lenet-mnist-001'", Integer.class);
        assertThat(count).isEqualTo(1);
    }

    @Test
    void recordsEndpointRequiresAuthAndValidatesPaging() throws Exception {
        assertThat(get("/api/recognition/records", null).statusCode()).isEqualTo(401);
        assertThat(get("/api/recognition/records?page=0&size=20", token).statusCode()).isEqualTo(400);
        assertThat(get("/api/recognition/records?page=1&size=0", token).statusCode()).isEqualTo(400);
        assertThat(get("/api/recognition/records?page=1&size=101", token).statusCode()).isEqualTo(400);
    }

    @Test
    void recordsArePagedDescendingAndScopedToCurrentUser() throws Exception {
        long uid = auth.authenticate("Bearer " + token).id();
        long modelId = models.resolveModelId(ModelRepository.BUILTIN_MODEL_ID);
        var other = auth.register(new RegisterRequest("other_" + System.nanoTime(), "fixture-password", null));
        records.insert(uid, modelId, "WEB", 7, 0.9, "[0.9]", 12, 1, null);
        records.insert(uid, modelId, "WEB", 3, 0.6, "[0.6]", 9, 1, null);
        records.insert(other.id(), modelId, "WEB", 5, 0.8, "[0.8]", 8, 1, null);

        var page = get("/api/recognition/records?page=1&size=2", token);
        assertThat(page.statusCode()).isEqualTo(200);
        assertThat((Integer) JsonPath.read(page.body(), "$.data.total")).isEqualTo(2);
        assertThat((Integer) JsonPath.read(page.body(), "$.data.items.length()")).isEqualTo(2);
        assertThat((Integer) JsonPath.read(page.body(), "$.data.items[0].predictedDigit")).isEqualTo(3);
        assertThat((Integer) JsonPath.read(page.body(), "$.data.items[1].predictedDigit")).isEqualTo(7);
    }

    @Test
    void failedRecordHasNullDigitAndConfidence() throws Exception {
        long uid = auth.authenticate("Bearer " + token).id();
        long modelId = models.resolveModelId(ModelRepository.BUILTIN_MODEL_ID);
        records.insert(uid, modelId, "WEB", null, null, null, 4, 0, "503");

        var page = get("/api/recognition/records?page=1&size=10", token);
        assertThat(page.statusCode()).isEqualTo(200);
        assertThat((Object) JsonPath.read(page.body(), "$.data.items[0].predictedDigit")).isNull();
        assertThat((Object) JsonPath.read(page.body(), "$.data.items[0].confidence")).isNull();
        assertThat((Integer) JsonPath.read(page.body(), "$.data.items[0].success")).isEqualTo(0);
        assertThat((String) JsonPath.read(page.body(), "$.data.items[0].errorCode")).isEqualTo("503");
    }

    @Test
    void veryLargePageDoesNotWrapBackToFirstPage() throws Exception {
        long uid = auth.authenticate("Bearer " + token).id();
        records.insert(uid, models.resolveModelId(ModelRepository.BUILTIN_MODEL_ID), "WEB", 2, 1.0, "[1.0]", 6, 1, null);
        var response = get("/api/recognition/records?page=1073741825&size=20", token);
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat((Integer) JsonPath.read(response.body(), "$.data.items.length()")).isZero();
    }

    @Test
    void wholeNumberConfidenceIsReadAsDouble() throws Exception {
        long uid = auth.authenticate("Bearer " + token).id();
        long modelId = models.resolveModelId(ModelRepository.BUILTIN_MODEL_ID);
        records.insert(uid, modelId, "WEB", 2, 1.0, "[1.0]", 6, 1, null);

        var page = get("/api/recognition/records?page=1&size=10", token);
        assertThat(page.statusCode()).isEqualTo(200);
        assertThat((Double) JsonPath.read(page.body(), "$.data.items[0].confidence")).isEqualTo(1.0);
    }
}
