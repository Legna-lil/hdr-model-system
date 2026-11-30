package com.hdr.backend;

import java.io.IOException;
import java.time.Duration;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.*;
import java.util.concurrent.atomic.AtomicInteger;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import static org.assertj.core.api.Assertions.assertThat;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties="app.db.path=target/api-regression-users.db")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@ExtendWith(OutputCaptureExtension.class)
class RecognitionApiTests extends AuthenticatedApiTest {
    static HttpServer python;
    static AtomicInteger calls = new AtomicInteger();
    static java.util.concurrent.atomic.AtomicReference<String> upgradeHeader = new java.util.concurrent.atomic.AtomicReference<>();
    static AtomicInteger upstreamStatus = new AtomicInteger(200);
    static java.util.concurrent.atomic.AtomicReference<String> forwarded = new java.util.concurrent.atomic.AtomicReference<>();
    static java.util.concurrent.atomic.AtomicReference<String> model = new java.util.concurrent.atomic.AtomicReference<>("lenet-mnist-001");
    @Value("${local.server.port}") int port;
    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) throws IOException {
        python = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        python.createContext("/predict", exchange -> {
            calls.incrementAndGet();
            upgradeHeader.set(exchange.getRequestHeaders().getFirst("Upgrade"));
            String requestBody = new String(exchange.getRequestBody().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            forwarded.set(requestBody);
            boolean ordered = exchange.getRequestURI().getPath().equals("/predict-ordered");
            if (!requestBody.contains("image-fixture") || !requestBody.contains(ordered ? "name=\"files\"" : "name=\"file\"")) { exchange.sendResponseHeaders(400, -1); exchange.close(); return; }
            String result = "{\"prediction\":7,\"confidence\":0.9,\"probabilities\":[0.01,0.01,0.01,0.01,0.01,0.01,0.01,0.9,0.02,0.01],\"modelId\":\"" + model.get() + "\"}";
            if (exchange.getRequestURI().getPath().equals("/predict-sequence")) {
                String zero = "{\"prediction\":0,\"confidence\":1,\"probabilities\":[1,0,0,0,0,0,0,0,0,0],\"modelId\":\"lenet-mnist-001\",\"box\":[%d,0,%d,20]}";
                result = "{\"text\":\"00\",\"modelId\":\"lenet-mnist-001\",\"digits\":[" + zero.formatted(0,10).replace("\"confidence\":1", "\"confidence\":0.6").replace("[1,0,0,0,0,0,0,0,0,0]", "[0.6,0.4,0,0,0,0,0,0,0,0]") + "," + zero.formatted(20,30) + "]}";
            }
            if (ordered) {
                result = """
                    {"text":"07","modelId":"lenet-mnist-001","digits":[
                     {"prediction":0,"confidence":0.7,"probabilities":[0.7,0.3,0,0,0,0,0,0,0,0],"modelId":"lenet-mnist-001"},
                     {"prediction":7,"confidence":0.9,"probabilities":[0.1,0,0,0,0,0,0,0.9,0,0],"modelId":"lenet-mnist-001"}]}
                    """;
            }
            if (exchange.getRequestURI().getPath().equals("/predict-scattered")) {
                result = """
                    {"text":"07","modelId":"lenet-mnist-001","digits":[
                     {"prediction":0,"confidence":0.7,"probabilities":[0.7,0.3,0,0,0,0,0,0,0,0],"modelId":"lenet-mnist-001","box":[10,15,30,45]},
                     {"prediction":7,"confidence":0.9,"probabilities":[0.1,0,0,0,0,0,0,0.9,0,0],"modelId":"lenet-mnist-001","box":[5,70,35,120]}]}
                    """;
            }
            byte[] content = result.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(upstreamStatus.get(), content.length);
            exchange.getResponseBody().write(content);
            exchange.close();
        });
        python.start();
        registry.add("model-service.base-url", () -> "http://127.0.0.1:" + python.getAddress().getPort());
    }
    @AfterAll static void stop() { python.stop(0); }
    HttpResponse<String> predict(String type, String data) throws Exception {
        return predict(type, data, "WEB");
    }
    HttpResponse<String> predict(String type, String data, String clientType) throws Exception {
        return predict(type,data,clientType,"/predict");
    }
    HttpResponse<String> predict(String type, String data, String clientType, String endpoint) throws Exception {
        String body = "--boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"digit.png\"\r\nContent-Type: " + type + "\r\n\r\n" + data + "\r\n--boundary--\r\n";
        return HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/recognition" + endpoint))
            .timeout(Duration.ofSeconds(5)).header("Authorization", "Bearer " + token).header("X-Client-Type", clientType).header("Content-Type", "multipart/form-data; boundary=boundary")
            .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
    }
    @Order(1) @Test void forwardsImageAndReturnsNonDemoPrediction() throws Exception {
        var result = predict("image/png", "image-fixture");
        assertThat(result.statusCode()).isEqualTo(200);
        assertThat(upgradeHeader.get()).isNull();
        assertThat(result.body()).contains("\"demo\":false", "\"prediction\":7", "lenet-mnist-001");
        assertThat((Boolean) JsonPath.read(result.body(), "$.data.historySaved")).isTrue();
        assertThat((Integer) JsonPath.read(result.body(), "$.data.recordId")).isPositive();
        long uid = auth.authenticate("Bearer " + token).id();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM recognition_record WHERE user_id=? AND success=1 AND predicted_digit=7", Integer.class, uid)).isEqualTo(1);
        var history = HttpClient.newHttpClient().send(HttpRequest.newBuilder(
                URI.create("http://127.0.0.1:" + port + "/api/recognition/records"))
                .header("Authorization", "Bearer " + token).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(history.statusCode()).isEqualTo(200);
        assertThat((Integer) JsonPath.read(history.body(), "$.data.total")).isEqualTo(1);
        assertThat((String) JsonPath.read(history.body(), "$.data.items[0].modelId")).isEqualTo("lenet-mnist-001");
        assertThat((String) JsonPath.read(history.body(), "$.data.items[0].probabilities")).contains("0.9");
    }
    @Order(4) @Test void androidSuccessAndFailureKeepTheirClientSource() throws Exception {
        assertThat(predict("image/png", "image-fixture", "ANDROID").statusCode()).isEqualTo(200);
        assertThat(predict("image/png", "", "ANDROID").statusCode()).isEqualTo(400);
        long uid = auth.authenticate("Bearer " + token).id();
        assertThat(jdbc.queryForList("SELECT client_type FROM recognition_record WHERE user_id=?", String.class, uid)).containsExactly("ANDROID", "ANDROID");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM recognition_record WHERE user_id=? AND success=0 AND predicted_digit IS NULL AND confidence IS NULL", Integer.class, uid)).isEqualTo(1);
    }
    @Order(5) @Test void databaseWriteFailureWarnsWithoutDiscardingPrediction(CapturedOutput output) throws Exception {
        jdbc.execute("CREATE TRIGGER reject_history_test BEFORE INSERT ON recognition_record BEGIN SELECT RAISE(FAIL, 'fixture write failure'); END");
        try {
            var response = predict("image/png", "image-fixture");
            assertThat(response.statusCode()).isEqualTo(200);
            assertThat((Integer) JsonPath.read(response.body(), "$.data.prediction")).isEqualTo(7);
            assertThat((Boolean) JsonPath.read(response.body(), "$.data.historySaved")).isFalse();
            assertThat(output.getOut()).contains("Recognition history write failed");
            assertThat(predict("image/png", "").statusCode()).isEqualTo(400);
            assertThat(output.getOut()).contains("success=false");
        } finally { jdbc.execute("DROP TRIGGER reject_history_test"); }
    }
    @Order(6) @Test void unexpectedModelCannotSilentlyReplaceSelectedModel() throws Exception {
        model.set("unregistered-fixture-model");
        try {
            var response = predict("image/png", "image-fixture");
            assertThat(response.statusCode()).isEqualTo(502);
        } finally { model.set("lenet-mnist-001"); }
    }
    @Order(7) @Test void selectedModelIsPinnedForwardedAndRecorded() throws Exception {
        long uid = auth.authenticate("Bearer " + token).id();
        jdbc.update("INSERT OR IGNORE INTO model(name,version,architecture,dataset_id) VALUES('selection-fixture','selection-fixture','lenet','mnist')");
        jdbc.update("UPDATE sys_user SET active_model_id=(SELECT id FROM model WHERE version='selection-fixture') WHERE id=?",uid);
        model.set("selection-fixture");
        try {
            var response = predict("image/png", "image-fixture");
            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(forwarded.get()).contains("name=\"modelId\"", "selection-fixture");
            assertThat((Boolean) JsonPath.read(response.body(), "$.data.historySaved")).isTrue();
            assertThat(jdbc.queryForObject("SELECT m.version FROM recognition_record r JOIN model m ON r.model_id=m.id WHERE r.user_id=?",String.class,uid)).isEqualTo("selection-fixture");
        } finally { model.set("lenet-mnist-001"); }
    }
    @Order(2) @Test void rejectsInvalidAndEmptyFilesBeforeCallingPython() throws Exception {
        int before = calls.get();
        assertThat(predict("text/plain", "invalid").statusCode()).isEqualTo(400);
        assertThat(predict("image/png", "").statusCode()).isEqualTo(400);
        assertThat(calls.get()).isEqualTo(before);
    }
    @Order(3) @Test void upstreamValidationAndServerErrorsHaveExplicitStatuses() throws Exception {
        try {
            upstreamStatus.set(400);
            assertThat(predict("image/png", "image-fixture").statusCode()).isEqualTo(400);
            upstreamStatus.set(500);
            assertThat(predict("image/png", "image-fixture").statusCode()).isEqualTo(502);
        } finally { upstreamStatus.set(200); }
    }
    @Order(8) @Test void sequenceCreatesOneHistoryRowAndKeepsLeadingZeros() throws Exception {
        var response = predict("image/png","image-fixture","ANDROID","/predict-sequence");
        assertThat(response.statusCode()).withFailMessage(response.body()).isEqualTo(200);
        assertThat((String) JsonPath.read(response.body(),"$.data.text")).isEqualTo("00");
        assertThat((Boolean) JsonPath.read(response.body(),"$.data.historySaved")).isTrue();
        assertThat((Integer) JsonPath.read(response.body(),"$.data.recordId")).isPositive();
        long uid = auth.authenticate("Bearer " + token).id();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM recognition_record WHERE user_id=?",Integer.class,uid)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT predicted_text FROM recognition_record WHERE user_id=?",String.class,uid)).isEqualTo("00");
        assertThat(jdbc.queryForObject("SELECT confidence FROM recognition_record WHERE user_id=?",Double.class,uid)).isEqualTo(0.8);
    }
    @Order(9) @Test void previewsDoNotSaveHistoryAndOrderedRetriesSaveExactlyOnce() throws Exception {
        assertThat(predict("image/png", "image-fixture", "ANDROID", "/preview").statusCode()).isEqualTo(200);
        long uid = auth.authenticate("Bearer " + token).id();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM recognition_record WHERE user_id=?", Integer.class, uid)).isZero();
        String submission = java.util.UUID.randomUUID().toString();
        String body = "--boundary\r\nContent-Disposition: form-data; name=\"submissionId\"\r\n\r\n" + submission + "\r\n";
        for (int digit : new int[]{0, 7}) {
            body += "--boundary\r\nContent-Disposition: form-data; name=\"files\"; filename=\"digit.png\"\r\n"
                + "Content-Type: image/png\r\n\r\nimage-fixture-" + digit + "\r\n";
        }
        body += "--boundary--\r\n";
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/recognition/predict-ordered"))
            .header("Authorization", "Bearer " + token).header("X-Client-Type", "ANDROID")
            .header("Content-Type", "multipart/form-data; boundary=boundary")
            .POST(HttpRequest.BodyPublishers.ofString(body)).build();
        var client = HttpClient.newHttpClient();
        var initial = client.send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(initial.statusCode()).withFailMessage(initial.body()).isEqualTo(200);
        assertThat((String) JsonPath.read(initial.body(), "$.data.text")).isEqualTo("07");
        assertThat((Boolean) JsonPath.read(initial.body(), "$.data.historySaved")).isTrue();
        long recordId = ((Number) JsonPath.read(initial.body(), "$.data.recordId")).longValue();
        assertThat(recordId).isPositive();
        assertThat(jdbc.queryForObject("SELECT id FROM recognition_record WHERE user_id=?", Long.class, uid)).isEqualTo(recordId);
        assertThat(forwarded.get().indexOf("image-fixture-0")).isLessThan(forwarded.get().indexOf("image-fixture-7"));
        assertThat(client.send(request, HttpResponse.BodyHandlers.ofString()).body()).isEqualTo(initial.body());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM recognition_record WHERE user_id=?", Integer.class, uid)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT confidence FROM recognition_record WHERE user_id=?", Double.class, uid)).isEqualTo(0.8);
    }

    @Order(10) @Test void scatteredKeepsBoxesAcrossRowsAndSavesOneHistory() throws Exception {
        var response = predict("image/png", "image-fixture", "ANDROID", "/predict-scattered");
        assertThat(response.statusCode()).withFailMessage(response.body()).isEqualTo(200);
        assertThat((String) JsonPath.read(response.body(), "$.data.text")).isEqualTo("07");
        assertThat((java.util.List<Integer>) JsonPath.read(response.body(), "$.data.digits[1].box"))
            .containsExactly(5, 70, 35, 120);
        assertThat((Boolean) JsonPath.read(response.body(), "$.data.historySaved")).isTrue();
        long uid = auth.authenticate("Bearer " + token).id();
        assertThat(jdbc.queryForList("SELECT predicted_text FROM recognition_record WHERE user_id=?", String.class, uid))
            .containsExactly("07");
        assertThat(jdbc.queryForObject("SELECT confidence FROM recognition_record WHERE user_id=?", Double.class, uid)).isEqualTo(0.8);
    }

    @Order(99) @Test void unavailablePythonReturns503WithoutPrediction() throws Exception {
        python.stop(0);
        var response = predict("image/png", "image-fixture");
        assertThat(response.statusCode()).isEqualTo(503);
        assertThat(response.body()).contains("\"data\":null");
    }
}
