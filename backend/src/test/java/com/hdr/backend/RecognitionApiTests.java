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

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties="app.db.path=target/api-regression-users.db")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class RecognitionApiTests extends AuthenticatedApiTest {
    static HttpServer python;
    static AtomicInteger calls = new AtomicInteger();
    static java.util.concurrent.atomic.AtomicReference<String> upgradeHeader = new java.util.concurrent.atomic.AtomicReference<>();
    static AtomicInteger upstreamStatus = new AtomicInteger(200);
    @Value("${local.server.port}") int port;
    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) throws IOException {
        python = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        python.createContext("/predict", exchange -> {
            calls.incrementAndGet();
            upgradeHeader.set(exchange.getRequestHeaders().getFirst("Upgrade"));
            String requestBody = new String(exchange.getRequestBody().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            if (!requestBody.contains("image-fixture") || !requestBody.contains("name=\"file\"")) { exchange.sendResponseHeaders(400, -1); exchange.close(); return; }
            String result = "{\"prediction\":7,\"confidence\":0.9,\"probabilities\":[0.01,0.01,0.01,0.01,0.01,0.01,0.01,0.9,0.02,0.01],\"modelId\":\"test-model\"}";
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
        String body = "--boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"digit.png\"\r\nContent-Type: " + type + "\r\n\r\n" + data + "\r\n--boundary--\r\n";
        return HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/recognition/predict"))
            .timeout(Duration.ofSeconds(5)).header("Authorization", "Bearer " + token).header("Content-Type", "multipart/form-data; boundary=boundary")
            .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
    }
    @Order(1) @Test void forwardsImageAndReturnsNonDemoPrediction() throws Exception {
        var result = predict("image/png", "image-fixture");
        assertThat(result.statusCode()).isEqualTo(200);
        assertThat(upgradeHeader.get()).isNull();
        assertThat(result.body()).contains("\"demo\":false", "\"prediction\":7", "test-model");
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
    @Order(99) @Test void unavailablePythonReturns503WithoutPrediction() throws Exception {
        python.stop(0);
        var response = predict("image/png", "image-fixture");
        assertThat(response.statusCode()).isEqualTo(503);
        assertThat(response.body()).contains("\"data\":null");
    }
}
