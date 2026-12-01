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
    properties = "app.db.path=target/dataset-admin-api-users.db")
class DatasetAdminApiTests extends AuthenticatedApiTest {
    private static final String DATASET_ID = "custom_0123456789abcdef0123456789abcdef";
    private static final String IMAGE = "0123456789abcdef.png";
    private static final String BOUNDARY = "hdr-dataset-admin-test";
    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static final AtomicReference<String> lastRequest = new AtomicReference<>();
    private static final AtomicInteger upstreamStatus = new AtomicInteger();
    private static HttpServer python;
    @Value("${local.server.port}") int port;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) throws IOException {
        python = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        python.createContext("/admin/datasets", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            lastRequest.set(exchange.getRequestMethod() + " " + exchange.getRequestURI()
                + " " + exchange.getRequestHeaders().getFirst("Content-Type") + " " + body);
            if (upstreamStatus.get() != 200) {
                reply(exchange, upstreamStatus.get(), "{\"detail\":\"类别 7 至少要保留 1 张图片\"}");
                return;
            }
            String path = exchange.getRequestURI().getPath();
            if (path.equals("/admin/datasets") && exchange.getRequestMethod().equals("POST")) {
                reply(exchange, 201, """
                    {"datasetId":"%s","name":"课堂演示集","ownerId":1,"datasetVersion":"empty","splitMode":"unset",
                     "trainCount":0,"validationCount":0,"trainClassCounts":[0,0,0,0,0,0,0,0,0,0],
                     "validationClassCounts":[0,0,0,0,0,0,0,0,0,0],"imageCount":0,"trainable":false,
                     "reasons":["数据集为空"],"updatedAt":"2026-11-30T12:00:00+08:00"}
                    """.formatted(DATASET_ID));
                return;
            }
            if (!path.equals("/admin/datasets")) {
                if (exchange.getRequestMethod().equals("POST")) {
                    reply(exchange, 200, "{\"added\":2,\"duplicates\":1,\"trainCount\":22,\"validationCount\":10,"
                        + "\"trainable\":true,\"reasons\":[]}");
                } else if (exchange.getRequestMethod().equals("DELETE")) {
                    reply(exchange, 200, "{\"deleted\":1,\"trainCount\":21,\"validationCount\":10,"
                        + "\"trainable\":true,\"reasons\":[]}");
                } else {
                    reply(exchange, 200, """
                        {"datasetId":"%s","split":"train","page":2,"size":1,"total":1,
                         "classCounts":[1,0,0,0,0,0,0,0,0,0],
                         "items":[{"name":"%s","label":3,"size":123,"thumbnailBase64":"iVBORw0KGgo="}]}
                        """.formatted(DATASET_ID, IMAGE));
                }
                return;
            }
            reply(exchange, 200, """
                [{"datasetId":"%s","name":"用户手写数字","ownerId":1,"datasetVersion":"fixture-v1","splitMode":"auto",
                  "trainCount":20,"validationCount":10,"trainClassCounts":[2,2,2,2,2,2,2,2,2,2],
                  "validationClassCounts":[1,1,1,1,1,1,1,1,1,1],"imageCount":30,"trainable":true,"reasons":[],
                  "updatedAt":"2026-11-29T12:00:00+08:00"}]
                """.formatted(DATASET_ID));
        });
        python.start();
        registry.add("model-service.base-url", () -> "http://127.0.0.1:" + python.getAddress().getPort());
    }

    @AfterAll static void stop() { python.stop(0); }

    @BeforeEach void resetFixtures() {
        lastRequest.set(null);
        upstreamStatus.set(200);
    }

    @Test void listsCustomDatasetsForAdminsOnly() throws Exception {
        var admin = send(HttpRequest.newBuilder(uri("/admin/datasets")), token);
        assertThat(admin.statusCode()).isEqualTo(200);
        assertThat(JsonPath.<String>read(admin.body(), "$.data[0].datasetId")).isEqualTo(DATASET_ID);
        assertThat(JsonPath.<Integer>read(admin.body(), "$.data[0].imageCount")).isEqualTo(30);
        assertThat(JsonPath.<Integer>read(admin.body(), "$.data[0].validationClassCounts[9]")).isEqualTo(1);
        assertThat(lastRequest.get()).startsWith("GET /admin/datasets ");

        var ordinary = send(HttpRequest.newBuilder(uri("/admin/datasets")), ordinaryToken());
        assertThat(ordinary.statusCode()).isEqualTo(403);
        assertThat(JsonPath.<String>read(ordinary.body(), "$.message")).isEqualTo("仅管理员可管理自定义数据集");
    }

    @Test void createsEmptyDatasetsWithTheAuthenticatedOwner() throws Exception {
        String owner = "\"ownerId\":" + auth.authenticate("Bearer " + token).id();
        var created = send(HttpRequest.newBuilder(uri("/admin/datasets"))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString("{\"name\":\"课堂演示集\",\"ownerId\":999999}")), token);
        assertThat(created.statusCode()).isEqualTo(200);
        assertThat(JsonPath.<String>read(created.body(), "$.data.datasetId")).isEqualTo(DATASET_ID);
        assertThat(JsonPath.<Boolean>read(created.body(), "$.data.trainable")).isFalse();
        assertThat(JsonPath.<String>read(created.body(), "$.data.reasons[0]")).isEqualTo("数据集为空");
        assertThat(lastRequest.get()).contains("POST /admin/datasets", "\"name\":\"课堂演示集\"", owner)
            .doesNotContain("999999");

        var blank = send(HttpRequest.newBuilder(uri("/admin/datasets"))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString("{\"name\":\"  \"}")), token);
        assertThat(blank.statusCode()).isEqualTo(400);

        var ordinary = send(HttpRequest.newBuilder(uri("/admin/datasets"))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString("{\"name\":\"x\"}")), ordinaryToken());
        assertThat(ordinary.statusCode()).isEqualTo(403);
    }

    @Test void proxiesSplitPageLabelAndThumbnails() throws Exception {
        var page = send(HttpRequest.newBuilder(uri("/admin/datasets/" + DATASET_ID + "/images?split=test&page=2&size=1&label=3")), token);
        assertThat(page.statusCode()).isEqualTo(200);
        assertThat(JsonPath.<String>read(page.body(), "$.data.items[0].name")).isEqualTo(IMAGE);
        assertThat(JsonPath.<Integer>read(page.body(), "$.data.items[0].label")).isEqualTo(3);
        assertThat(JsonPath.<String>read(page.body(), "$.data.items[0].thumbnailBase64")).isEqualTo("iVBORw0KGgo=");
        assertThat(lastRequest.get()).contains("/admin/datasets/" + DATASET_ID + "/images?split=test&page=2&size=1&label=3");
    }

    @Test void rejectsInvalidPagingAndSplitBeforeProxying() throws Exception {
        for (String query : new String[]{"?split=validation", "?page=0", "?size=0", "?size=201", "?label=x"}) {
            var response = send(HttpRequest.newBuilder(uri("/admin/datasets/" + DATASET_ID + "/images" + query)), token);
            assertThat(response.statusCode()).as(query).isEqualTo(400);
        }
        assertThat(send(HttpRequest.newBuilder(uri("/admin/datasets/evil/images")), token).statusCode()).isEqualTo(400);
        assertThat(lastRequest.get()).isNull();
    }

    @Test void forwardsBatchUploadAndChecksLimits() throws Exception {
        var uploaded = upload(token, DATASET_ID, "train", "3", 2);
        assertThat(uploaded.statusCode()).isEqualTo(200);
        assertThat(JsonPath.<Integer>read(uploaded.body(), "$.data.added")).isEqualTo(2);
        assertThat(lastRequest.get()).contains("POST /admin/datasets/" + DATASET_ID + "/images",
            "multipart/form-data", "name=\"split\"", "name=\"label\"", "name=\"files\"; filename=\"digit.png\"")
            .doesNotContain("name=\"ownerId\"");

        var wrongType = upload(token, DATASET_ID, "train", "3", 1, "text/plain");
        assertThat(wrongType.statusCode()).isEqualTo(400);

        var jpeg = upload(token, DATASET_ID, "train", "3", 1, "image/jpeg");
        assertThat(jpeg.statusCode()).isEqualTo(400);
        assertThat(JsonPath.<String>read(jpeg.body(), "$.message")).isEqualTo("仅支持 28×28 灰度 PNG 图片");

        var tooLarge = upload(token, DATASET_ID, "train", "3", 1, "image/png", 2 * 1024 * 1024 + 1);
        assertThat(tooLarge.statusCode()).isEqualTo(413);
    }

    @Test void uploadAndDeleteCanOmitSplitForTheUnifiedPool() throws Exception {
        var uploaded = upload(token, DATASET_ID, null, "3", 1);
        assertThat(uploaded.statusCode()).isEqualTo(200);
        assertThat(lastRequest.get()).contains("name=\"split\"", "train");
        var deleted = send(HttpRequest.newBuilder(uri("/admin/datasets/" + DATASET_ID + "/images"))
            .header("Content-Type", "application/json")
            .method("DELETE", HttpRequest.BodyPublishers.ofString("{\"names\":[\"" + IMAGE + "\"]}")), token);
        assertThat(deleted.statusCode()).isEqualTo(200);
        assertThat(lastRequest.get()).contains("\"split\":\"train\"");
    }

    @Test void deletesSelectedImagesAndPreservesUpstreamErrors() throws Exception {
        var deleted = send(HttpRequest.newBuilder(uri("/admin/datasets/" + DATASET_ID + "/images"))
            .header("Content-Type", "application/json")
            .method("DELETE", HttpRequest.BodyPublishers.ofString(
                "{\"split\":\"test\",\"names\":[\"" + IMAGE + "\"]}")), token);
        assertThat(deleted.statusCode()).isEqualTo(200);
        assertThat(JsonPath.<Integer>read(deleted.body(), "$.data.deleted")).isEqualTo(1);
        assertThat(lastRequest.get()).contains("DELETE /admin/datasets/" + DATASET_ID + "/images")
            .contains("\"split\":\"test\"").contains(IMAGE);

        var invalidName = send(HttpRequest.newBuilder(uri("/admin/datasets/" + DATASET_ID + "/images"))
            .header("Content-Type", "application/json")
            .method("DELETE", HttpRequest.BodyPublishers.ofString("{\"split\":\"train\",\"names\":[\"../x.png\"]}")), token);
        assertThat(invalidName.statusCode()).isEqualTo(400);

        upstreamStatus.set(400);
        var upstream = send(HttpRequest.newBuilder(uri("/admin/datasets/" + DATASET_ID + "/images"))
            .header("Content-Type", "application/json")
            .method("DELETE", HttpRequest.BodyPublishers.ofString("{\"split\":\"train\",\"names\":[\"" + IMAGE + "\"]}")), token);
        assertThat(upstream.statusCode()).isEqualTo(400);
        assertThat(JsonPath.<String>read(upstream.body(), "$.message")).isEqualTo("类别 7 至少要保留 1 张图片");
    }

    private String ordinaryToken() {
        String username = "dsu_" + System.nanoTime();
        auth.register(new RegisterRequest(username, "fixture-password", null));
        return auth.login(new LoginRequest(username, "fixture-password")).token();
    }

    private HttpResponse<String> upload(String bearer, String id, String split, String label, int files) throws Exception {
        return upload(bearer, id, split, label, files, "image/png");
    }

    private HttpResponse<String> upload(String bearer, String id, String split, String label, int files,
                                        String contentType) throws Exception {
        return upload(bearer, id, split, label, files, contentType, 8);
    }

    private HttpResponse<String> upload(String bearer, String id, String split, String label, int files,
                                        String contentType, int size) throws Exception {
        String splitPart = split == null ? "" : "--" + BOUNDARY
            + "\r\nContent-Disposition: form-data; name=\"split\"\r\n\r\n" + split + "\r\n";
        String beginning = splitPart + "--" + BOUNDARY + "\r\nContent-Disposition: form-data; name=\"label\"\r\n\r\n"
            + label + "\r\n";
        var publisher = HttpRequest.BodyPublishers.ofString(beginning);
        for (int index = 0; index < files; index++) {
            String header = "--" + BOUNDARY + "\r\nContent-Disposition: form-data; name=\"files\"; filename=\"digit.png\"\r\n"
                + "Content-Type: " + contentType + "\r\n\r\n";
            publisher = HttpRequest.BodyPublishers.concat(publisher,
                HttpRequest.BodyPublishers.ofString(header), HttpRequest.BodyPublishers.ofByteArray(new byte[size]));
        }
        publisher = HttpRequest.BodyPublishers.concat(publisher,
            HttpRequest.BodyPublishers.ofString("\r\n--" + BOUNDARY + "--\r\n"));
        return send(HttpRequest.newBuilder(uri("/admin/datasets/" + id + "/images"))
            .header("Content-Type", "multipart/form-data; boundary=" + BOUNDARY)
            .POST(publisher), bearer);
    }

    private HttpResponse<String> send(HttpRequest.Builder request, String bearer) throws Exception {
        if (bearer != null) request.header("Authorization", "Bearer " + bearer);
        return HTTP.send(request.timeout(Duration.ofSeconds(20)).build(), HttpResponse.BodyHandlers.ofString());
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
