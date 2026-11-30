package com.hdr.backend;

import com.hdr.backend.dto.AuthData.LoginRequest;
import com.hdr.backend.dto.AuthData.RegisterRequest;
import com.jayway.jsonpath.JsonPath;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "app.db.path=target/training-dataset-api-users.db")
class TrainingDatasetApiTests extends AuthenticatedApiTest {
    private static final String DATASET_ID = "custom_0123456789abcdef0123456789abcdef";
    private static final String BOUNDARY = "hdr-dataset-test";
    private static final byte[] ZIP = {'P', 'K', 3, 4, 7};
    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static final AtomicReference<String> uploadBody = new AtomicReference<>();
    private static final AtomicReference<String> optionsQuery = new AtomicReference<>();
    private static final AtomicInteger uploadStatus = new AtomicInteger();
    private static final AtomicLong datasetOwner = new AtomicLong();
    private static HttpServer python;
    @Value("${local.server.port}") int port;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) throws IOException {
        python = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        python.createContext("/training/datasets", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            uploadBody.set(body);
            int status = uploadStatus.get();
            String id = body.contains("\r\n\r\ntrue\r\n") ? "null" : "\"" + DATASET_ID + "\"";
            String result = switch (status) {
                case 400 -> "{\"detail\":\"ZIP 中存在无效标签\"}";
                case 413 -> "{\"detail\":\"解压大小超过限制\"}";
                default -> """
                    {"datasetId":%s,"name":"用户手写数字","datasetVersion":"fixture-v1",
                     "classCounts":[3,3,3,3,3,3,3,3,3,3],"trainCount":20,"validationCount":10,
                     "duplicateCount":2,"previews":[{"label":0,"pngBase64":"aGVsbG8="}]}
                    """.formatted(id);
            };
            reply(exchange, status, result);
        });
        python.createContext("/training/options", exchange -> {
            String query = exchange.getRequestURI().getQuery();
            optionsQuery.set(query);
            String custom = ("ownerId=" + datasetOwner.get()).equals(query) ? """
                ,{"datasetId":"%s","name":"用户手写数字","source":"upload","classCounts":[3,3,3,3,3,3,3,3,3,3],
                  "trainCount":20,"validationCount":10,"splitMode":"auto","trainable":true,"reasons":[]}
                """.formatted(DATASET_ID) : "";
            reply(exchange, 200, """
                {"datasets":[{"datasetId":"mnist","name":"MNIST"}%s],"modelTypes":[],"compatibility":[],
                 "defaults":{},"constraints":{},"optimizers":[],"schedulers":[],"onlineTrainingAvailable":true}
                """.formatted(custom));
        });
        python.start();
        registry.add("model-service.base-url", () -> "http://127.0.0.1:" + python.getAddress().getPort());
    }

    @AfterAll static void stop() { python.stop(0); }

    @BeforeEach void resetFixtures() {
        datasetOwner.set(auth.authenticate("Bearer " + token).id());
        uploadBody.set(null);
        optionsQuery.set(null);
        uploadStatus.set(200);
    }

    @Test void forwardsAuthenticatedOwnerForPreflightAndImport() throws Exception {
        var preview = upload("/training/datasets", token, ZIP, null);
        assertThat(preview.statusCode()).isEqualTo(200);
        assertThat(JsonPath.<Integer>read(preview.body(), "$.code")).isEqualTo(200);
        assertThat(JsonPath.<String>read(preview.body(), "$.data.datasetId")).isNull();
        assertThat(JsonPath.<String>read(preview.body(), "$.data.previews[0].pngBase64")).isEqualTo("aGVsbG8=");
        assertThat(uploadBody.get()).contains("name=\"file\"; filename=\"dataset.zip\"", "PK\u0003\u0004\u0007",
            "\r\n\r\n用户手写数字\r\n", "\r\n\r\ntrue\r\n", "\r\n\r\n" + datasetOwner.get() + "\r\n")
            .doesNotContain("\r\n\r\n999999\r\n");

        var imported = upload("/training/datasets", token, ZIP, false);
        assertThat(imported.statusCode()).isEqualTo(200);
        assertThat(JsonPath.<String>read(imported.body(), "$.data.datasetId")).isEqualTo(DATASET_ID);
        assertThat(JsonPath.<Integer>read(imported.body(), "$.data.trainCount")).isEqualTo(20);
        assertThat(uploadBody.get()).contains("\r\n\r\nfalse\r\n");
    }

    @Test void optionsUseOnlyTheAuthenticatedOwner() throws Exception {
        String username = "dataset_other_" + System.nanoTime();
        var other = auth.register(new RegisterRequest(username, "fixture-password", null));
        String otherToken = auth.login(new LoginRequest(username, "fixture-password")).token();

        var owned = send(HttpRequest.newBuilder(uri("/training/options?ownerId=" + other.id())), token);
        assertThat(owned.statusCode()).isEqualTo(200);
        assertThat(optionsQuery.get()).isEqualTo("ownerId=" + datasetOwner.get());
        assertThat(JsonPath.<String>read(owned.body(), "$.data.datasets[1].datasetId")).isEqualTo(DATASET_ID);
        assertThat(JsonPath.<String>read(owned.body(), "$.data.datasets[1].source")).isEqualTo("upload");
        assertThat(JsonPath.<Integer>read(owned.body(), "$.data.datasets[1].classCounts[9]")).isEqualTo(3);
        assertThat(JsonPath.<Integer>read(owned.body(), "$.data.datasets[1].validationCount")).isEqualTo(10);
        assertThat(JsonPath.<String>read(owned.body(), "$.data.datasets[1].splitMode")).isEqualTo("auto");
        assertThat(JsonPath.<Boolean>read(owned.body(), "$.data.datasets[1].trainable")).isTrue();

        var nonOwner = send(HttpRequest.newBuilder(uri("/training/options?ownerId=" + datasetOwner.get())), otherToken);
        assertThat(nonOwner.statusCode()).isEqualTo(200);
        assertThat(optionsQuery.get()).isEqualTo("ownerId=" + other.id());
        assertThat(nonOwner.body()).contains("mnist").doesNotContain(DATASET_ID);
    }

    @Test void rejectsAnonymousUploadsBeforeProxying() throws Exception {
        assertThat(upload("/training/datasets", null, ZIP, true).statusCode()).isEqualTo(401);
        assertThat(uploadBody.get()).isNull();
    }

    @Test void rejectsImportsFromOrdinaryUsers() throws Exception {
        String username = "du_" + System.nanoTime();
        auth.register(new RegisterRequest(username, "fixture-password", null));
        String ordinary = auth.login(new LoginRequest(username, "fixture-password")).token();
        var response = upload("/training/datasets", ordinary, ZIP, true);
        assertThat(response.statusCode()).isEqualTo(403);
        assertThat(JsonPath.<String>read(response.body(), "$.message")).isEqualTo("仅管理员可导入自定义数据集");
        assertThat(uploadBody.get()).isNull();
    }

    @Test void preservesUpstreamValidationAndSizeDetails() throws Exception {
        uploadStatus.set(400);
        var invalid = upload("/training/datasets", token, ZIP, true);
        assertThat(invalid.statusCode()).isEqualTo(400);
        assertThat(JsonPath.<String>read(invalid.body(), "$.message")).isEqualTo("ZIP 中存在无效标签");

        uploadStatus.set(413);
        var tooLarge = upload("/training/datasets", token, ZIP, true);
        assertThat(tooLarge.statusCode()).isEqualTo(413);
        assertThat(JsonPath.<String>read(tooLarge.body(), "$.message")).isEqualTo("解压大小超过限制");
    }

    @Test void appliesDatasetAndRecognitionUploadLimits() throws Exception {
        var tooLarge = upload("/training/datasets", token, new byte[10 * 1024 * 1024 + 1], true);
        assertThat(tooLarge.statusCode()).isEqualTo(413);
        assertThat(tooLarge.body()).contains("10 MiB");
        assertThat(uploadBody.get()).isNull();

        var allowed = upload("/training/datasets", token, new byte[10 * 1024 * 1024], true);
        assertThat(allowed.statusCode()).isEqualTo(200);
        assertThat(uploadBody.get()).isNotNull();

        var recognition = upload("/recognition/preview", token, new byte[2 * 1024 * 1024 + 1], null);
        assertThat(recognition.statusCode()).isEqualTo(413);
        assertThat(recognition.body()).contains("2 MB");
    }

    private HttpResponse<String> upload(String path, String bearer, byte[] file, Boolean validateOnly) throws Exception {
        String start = "--" + BOUNDARY + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"input.zip\"\r\n"
            + "Content-Type: application/zip\r\n\r\n";
        String end = field("name", "用户手写数字") + field("ownerId", "999999");
        if (validateOnly != null) end += field("validateOnly", validateOnly.toString());
        end += "\r\n--" + BOUNDARY + "--\r\n";
        return send(HttpRequest.newBuilder(uri(path)).header("Content-Type", "multipart/form-data; boundary=" + BOUNDARY)
            .POST(HttpRequest.BodyPublishers.concat(HttpRequest.BodyPublishers.ofString(start),
                HttpRequest.BodyPublishers.ofByteArray(file), HttpRequest.BodyPublishers.ofString(end))), bearer);
    }

    private static String field(String name, String value) {
        return "\r\n--" + BOUNDARY + "\r\nContent-Disposition: form-data; name=\"" + name + "\"\r\n\r\n" + value;
    }

    private HttpResponse<String> send(HttpRequest.Builder request, String bearer) throws Exception {
        if (bearer != null) request.header("Authorization", "Bearer " + bearer);
        return HTTP.send(request.timeout(Duration.ofSeconds(15)).build(), HttpResponse.BodyHandlers.ofString());
    }

    private URI uri(String path) { return URI.create("http://127.0.0.1:" + port + "/api" + path); }

    private static void reply(HttpExchange exchange, int status, String result) throws IOException {
        byte[] bytes = result.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        try {
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
        } finally {
            exchange.close();
        }
    }
}
