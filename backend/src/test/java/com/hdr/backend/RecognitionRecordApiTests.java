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
    void clearingHistoryIsAuthenticatedScopedAndRepeatable() throws Exception {
        long uid = auth.authenticate("Bearer " + token).id();
        var other = auth.register(new RegisterRequest("other_" + System.nanoTime(), "fixture-password", null));
        long modelId = models.resolveModelId(ModelRepository.BUILTIN_MODEL_ID);
        records.insert(uid, modelId, "WEB", 7, 0.9, "[]", 12, 1, null);
        records.insert(uid, modelId, "ANDROID", null, null, null, 12, 0, "503");
        records.insert(other.id(), modelId, "WEB", 5, 0.8, "[]", 8, 1, null);
        var uri = URI.create("http://localhost:" + port + "/api/recognition/records?userId=" + other.id());
        var client = HttpClient.newHttpClient();
        assertThat(client.send(HttpRequest.newBuilder(uri).DELETE().build(), HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(401);
        var request = HttpRequest.newBuilder(uri).header("Authorization", "Bearer " + token).DELETE().build();
        assertThat(client.send(request, HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(200);
        assertThat(records.findPage(uid, 1, 10).total()).isZero();
        assertThat(records.findPage(other.id(), 1, 10).total()).isEqualTo(1);
        assertThat(client.send(request, HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM model WHERE id=?", Integer.class, modelId)).isEqualTo(1);
        String otherToken = auth.login(new com.hdr.backend.dto.AuthData.LoginRequest(other.username(), "fixture-password")).token();
        assertThat(client.send(HttpRequest.newBuilder(uri).header("Authorization", "Bearer " + otherToken).DELETE().build(),
                HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(200);
        assertThat(records.findPage(other.id(), 1, 10).total()).isZero();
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

    @Test
    void recordFiltersEndpointRequiresAuthAndListsOnlyOwnModels() throws Exception {
        assertThat(get("/api/recognition/record-filters", null).statusCode()).isEqualTo(401);
        long uid = auth.authenticate("Bearer " + token).id();
        long builtin = models.resolveModelId(ModelRepository.BUILTIN_MODEL_ID);
        jdbc.update("INSERT OR IGNORE INTO model(name,version,architecture,dataset_id) VALUES('filter-a','filter-a','lenet','mnist')");
        long midA = jdbc.queryForObject("SELECT id FROM model WHERE version='filter-a'", Long.class);
        var other = auth.register(new RegisterRequest("filters_" + System.nanoTime(), "fixture-password", null));
        records.insert(uid, midA, "WEB", 1, 0.9, "[]", 1, 1, null);
        records.insert(uid, midA, "WEB", 2, 0.8, "[]", 1, 1, null);
        records.insert(uid, builtin, "WEB", 3, 0.7, "[]", 1, 1, null);
        records.insert(other.id(), builtin, "WEB", 4, 0.6, "[]", 1, 1, null);

        var response = get("/api/recognition/record-filters", token);
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat((java.util.List<String>) JsonPath.read(response.body(), "$.data.models"))
                .containsExactly("filter-a", ModelRepository.BUILTIN_MODEL_ID);
        var emptyResults = get("/api/recognition/records?success=0", token);
        assertThat((Integer) JsonPath.read(emptyResults.body(), "$.data.total")).isZero();
        assertThat((Integer) JsonPath.read(response.body(), "$.data.total")).isEqualTo(3);
    }

    @Test
    void recordsEndpointFiltersByModelClientTypeAndSuccess() throws Exception {
        long uid = auth.authenticate("Bearer " + token).id();
        long builtin = models.resolveModelId(ModelRepository.BUILTIN_MODEL_ID);
        jdbc.update("INSERT OR IGNORE INTO model(name,version,architecture,dataset_id) VALUES('filter-b','filter-b','lenet','mnist')");
        long midB = jdbc.queryForObject("SELECT id FROM model WHERE version='filter-b'", Long.class);
        var other = auth.register(new RegisterRequest("filterb_" + System.nanoTime(), "fixture-password", null));
        records.insert(uid, builtin, "WEB", 1, 0.9, "[]", 1, 1, null);
        records.insert(uid, builtin, "ANDROID", null, null, null, 1, 0, "503");
        records.insert(uid, midB, "WEB", 2, 0.8, "[]", 1, 1, null);
        records.insert(other.id(), builtin, "WEB", 3, 0.7, "[]", 1, 1, null);

        var byModel = get("/api/recognition/records?page=1&size=10&model=" + ModelRepository.BUILTIN_MODEL_ID, token);
        assertThat(byModel.statusCode()).isEqualTo(200);
        assertThat((Integer) JsonPath.read(byModel.body(), "$.data.total")).isEqualTo(2);
        assertThat((Integer) JsonPath.read(byModel.body(), "$.data.items.length()")).isEqualTo(2);

        var byClient = get("/api/recognition/records?page=1&size=10&clientType=ANDROID", token);
        assertThat((Integer) JsonPath.read(byClient.body(), "$.data.total")).isEqualTo(1);
        assertThat((Integer) JsonPath.read(byClient.body(), "$.data.items[0].success")).isEqualTo(0);

        var bySuccess = get("/api/recognition/records?page=1&size=10&success=0", token);
        assertThat((Integer) JsonPath.read(bySuccess.body(), "$.data.total")).isEqualTo(1);

        var combined = get("/api/recognition/records?page=1&size=10&model=" + ModelRepository.BUILTIN_MODEL_ID + "&success=1", token);
        assertThat((Integer) JsonPath.read(combined.body(), "$.data.total")).isEqualTo(1);
        assertThat((Integer) JsonPath.read(combined.body(), "$.data.items[0].predictedDigit")).isEqualTo(1);

        var none = get("/api/recognition/records?page=1&size=10&model=nope", token);
        assertThat(none.statusCode()).isEqualTo(200);
        assertThat((Integer) JsonPath.read(none.body(), "$.data.total")).isEqualTo(0);
        assertThat((Integer) JsonPath.read(none.body(), "$.data.items.length()")).isEqualTo(0);
    }

    @Test
    void recordsEndpointRejectsInvalidFilters() throws Exception {
        assertThat(get("/api/recognition/records?page=1&size=20&clientType=MOBILE", token).statusCode()).isEqualTo(400);
        assertThat(get("/api/recognition/records?page=1&size=20&success=2", token).statusCode()).isEqualTo(400);
        assertThat(get("/api/recognition/records?page=1&size=20&model=" + "x".repeat(81), token).statusCode()).isEqualTo(400);
    }

    @Test
    void manualVerificationIsOwnerScopedAndLimitedToSuccessfulRecords() throws Exception {
        long uid = auth.authenticate("Bearer " + token).id();
        long modelId = models.resolveModelId(ModelRepository.BUILTIN_MODEL_ID);
        long recordId = records.insert(uid, modelId, "WEB", 7, 0.9, "[]", 12, 1, null);
        long failedId = records.insert(uid, modelId, "WEB", null, null, null, 12, 0, "503");

        assertThat(post("/api/recognition/records/" + recordId + "/verify", "{\"correct\":true}", null).statusCode()).isEqualTo(401);
        assertThat(post("/api/recognition/records/" + recordId + "/verify", "{}", token).statusCode()).isEqualTo(400);

        var wrong = post("/api/recognition/records/" + recordId + "/verify", "{\"correct\":false}", token);
        assertThat(wrong.statusCode()).isEqualTo(200);
        assertThat((Integer) JsonPath.read(wrong.body(), "$.data.verified")).isZero();
        assertThat(jdbc.queryForObject("SELECT verified FROM recognition_record WHERE id=?", Integer.class, recordId)).isZero();
        assertThat(jdbc.queryForObject("SELECT verified_at FROM recognition_record WHERE id=?", String.class, recordId)).isNotBlank();

        var correct = post("/api/recognition/records/" + recordId + "/verify", "{\"correct\":true}", token);
        assertThat(correct.statusCode()).isEqualTo(200);
        assertThat((Integer) JsonPath.read(correct.body(), "$.data.verified")).isEqualTo(1);
        var page = get("/api/recognition/records?page=1&size=10", token);
        java.util.List<Integer> verified = JsonPath.read(page.body(),
                "$.data.items[?(@.id == " + recordId + ")].verified");
        assertThat(verified).containsExactly(1);

        assertThat(post("/api/recognition/records/" + failedId + "/verify", "{\"correct\":true}", token).statusCode()).isEqualTo(409);

        var other = auth.register(new RegisterRequest("verify_" + System.nanoTime(), "fixture-password", null));
        String otherToken = auth.login(new com.hdr.backend.dto.AuthData.LoginRequest(other.username(), "fixture-password")).token();
        assertThat(post("/api/recognition/records/" + recordId + "/verify", "{\"correct\":true}", otherToken).statusCode()).isEqualTo(404);
        assertThat(post("/api/recognition/records/999999/verify", "{\"correct\":true}", token).statusCode()).isEqualTo(404);
    }

    private HttpResponse<String> post(String path, String body, String bearer) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .POST(HttpRequest.BodyPublishers.ofString(body == null ? "" : body));
        if (body != null) builder.header("Content-Type", "application/json");
        if (bearer != null) builder.header("Authorization", "Bearer " + bearer);
        return HttpClient.newHttpClient().send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }
}
