package com.hdr.backend;

import com.sun.net.httpserver.HttpServer;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.*;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties="app.db.path=target/api-regression-users.db")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class ExperimentApiTests extends AuthenticatedApiTest {
    static HttpServer python;
    static ExecutorService executor = Executors.newCachedThreadPool();
    static AtomicInteger upstream = new AtomicInteger(200);
    static AtomicReference<String> modelList = new AtomicReference<>();
    static AtomicBoolean delay = new AtomicBoolean(false);
    static AtomicReference<String> path = new AtomicReference<>();
    @Value("${local.server.port}") int port;
    static final String TASK = """
        {"id":"lenet_mnist","name":"fixture","kind":"historical","status":"历史实验记录",
         "epochCount":3,"configuredEpochs":3,"bestAccuracy":92.5,"bestEpoch":2,
         "parameters":{"dataset":"MNIST","model":"lenet","epochs":3,"batchSize":8,"learningRate":0.01},
         "epochs":[1,2,3],"metrics":[{"epoch":1,"trainLoss":0.9,"testAccuracy":80.0}]}
        """;
    static final String MODEL = """
        {"id":"lenet-mnist-001","name":"lenet","architecture":"lenet","active":true,
         "accuracy":92.5,"bestEpoch":2,"experimentId":"lenet_mnist","weights":[]}
        """;
    static final String OPTIONS = """
        {"datasets":[{"datasetId":"fixture_digits","name":"Fixture Digits","inputShape":[1,28,28],
          "numClasses":10,"availability":"available"}],
         "modelTypes":[{"modelType":"fixture_net","name":"Fixture Net","availability":"available"}],
         "compatibility":[{"datasetId":"fixture_digits","modelType":"fixture_net","compatible":true,"reasons":[]}],
         "defaults":{"datasetId":"fixture_digits","modelType":"fixture_net","epochs":7,"learningRate":0.02},
         "constraints":{"epochs":{"type":"integer","min":1,"max":20}},
         "optimizers":["sgd"],"schedulers":["none"],"onlineTrainingAvailable":false}
        """;
    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) throws Exception {
        python = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        python.setExecutor(executor);
        python.createContext("/", exchange -> {
            path.set(exchange.getRequestURI().getPath());
            if (delay.get()) try { Thread.sleep(700); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            String result = path.get().equals("/training/options") ? OPTIONS : path.get().endsWith("/ready") ? "{\"modelId\":\"candidate\",\"ready\":true}" : path.get().equals("/models") ? (modelList.get() == null ? "[" + MODEL + "]" : modelList.get()) :
                path.get().equals("/experiments") ? "[" + TASK + "]" : TASK;
            byte[] bytes = result.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            try { exchange.sendResponseHeaders(upstream.get(), bytes.length); exchange.getResponseBody().write(bytes); }
            finally { exchange.close(); }
        });
        python.start();
        registry.add("model-service.base-url", () -> "http://127.0.0.1:" + python.getAddress().getPort());
        registry.add("model-service.read-timeout-ms", () -> 250);
    }
    @AfterAll static void stop() { python.stop(0); executor.shutdownNow(); }
    HttpResponse<String> get(String endpoint) throws Exception {
        return HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api"+endpoint)).header("Authorization", "Bearer " + token).build(), HttpResponse.BodyHandlers.ofString());
    }
    @Order(1) @Test void realRoutesForwardMetadataWithoutDemoFallback() throws Exception {
        for (String endpoint : new String[]{"/training/tasks", "/training/tasks/lenet_mnist", "/models", "/dashboard/summary"}) {
            var response = get(endpoint);
            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(response.body()).contains("\"demo\":false");
            assertThat(response.body()).contains(endpoint.equals("/models") ? "lenet-mnist-001" : "92.5");
        }
        assertThat(get("/dashboard/summary").body()).contains("\"modelCount\":1", "\"trainingTasks\":1", "\"activeModels\":1").doesNotContain("1568");
    }
    @Order(2) @Test void keepsLegacyTaskOneAliasAndRejectsBadIdentifiers() throws Exception {
        assertThat(get("/training/tasks/1").statusCode()).isEqualTo(200);
        assertThat(path.get()).isEqualTo("/experiments/lenet_mnist");
        assertThat(get("/training/tasks/0").statusCode()).isEqualTo(400);
        assertThat(get("/training/tasks/bad.id").statusCode()).isEqualTo(400);
    }
    @Order(2) @Test void optionsComeFromPythonRatherThanJavaDefaults() throws Exception {
        var response = get("/training/options");
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("\"demo\":false", "fixture_digits", "fixture_net", "\"epochs\":7", "\"onlineTrainingAvailable\":false");
        assertThat(path.get()).isEqualTo("/training/options");
        try {
            upstream.set(503);
            assertThat(get("/training/options").statusCode()).isEqualTo(502);
        } finally { upstream.set(200); }
    }
    @org.springframework.beans.factory.annotation.Autowired com.hdr.backend.repository.ModelRepository selections;
    @Order(2) @Test void selectionIsPerUserAndFailureKeepsOldModel() throws Exception {
        long uid = auth.authenticate("Bearer " + token).id();
        var other = auth.register(new com.hdr.backend.dto.AuthData.RegisterRequest("select_" + System.nanoTime(), "fixture-password", null));
        modelList.set("[" + MODEL + ",{\"id\":\"candidate\",\"name\":\"candidate\",\"architecture\":\"lenet\",\"datasetId\":\"emnist_mnist\",\"active\":false,\"ownerId\":" + uid + "}]");
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/models/candidate/activate"))
            .header("Authorization","Bearer " + token).header("X-Client-Type","WEB")
            .POST(HttpRequest.BodyPublishers.noBody()).build();
        try {
            var android = HttpRequest.newBuilder(request.uri()).header("Authorization","Bearer " + token)
                .header("X-Client-Type","ANDROID").POST(HttpRequest.BodyPublishers.noBody()).build();
            path.set(null);
            assertThat(HttpClient.newHttpClient().send(android,HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(403);
            assertThat(path.get()).isNull();
            assertThat(selections.current(uid)).isEqualTo("lenet-mnist-001");
            var selected = HttpClient.newHttpClient().send(request,HttpResponse.BodyHandlers.ofString());
            assertThat(selected.statusCode()).withFailMessage(selected.body()).isEqualTo(200);
            assertThat(selections.current(uid)).isEqualTo("candidate");
            assertThat(jdbc.queryForObject("SELECT dataset_id FROM model WHERE version='candidate'",String.class)).isEqualTo("emnist_mnist");
            assertThat(get("/models").body()).contains("\"datasetId\":\"emnist_mnist\"");
            assertThat(selections.current(other.id())).isEqualTo("lenet-mnist-001");
            assertThat(get("/models").body()).contains("\"active\":true");
            String otherToken = auth.login(new com.hdr.backend.dto.AuthData.LoginRequest(other.username(),"fixture-password")).token();
            var denied = HttpRequest.newBuilder(request.uri()).header("Authorization","Bearer " + otherToken).POST(HttpRequest.BodyPublishers.noBody()).build();
            path.set(null);
            assertThat(HttpClient.newHttpClient().send(denied,HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(403);
            assertThat(path.get()).isNull();
            assertThat(selections.current(other.id())).isEqualTo("lenet-mnist-001");
            upstream.set(503);
            assertThat(HttpClient.newHttpClient().send(request,HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(502);
            assertThat(selections.current(uid)).isEqualTo("candidate");
        } finally { upstream.set(200); modelList.set(null); }
    }
    @Order(3) @Test void upstreamErrorsAndTimeoutDoNotReturnDemoData() throws Exception {
        try {
            upstream.set(404);
            assertThat(get("/training/tasks/unknown").statusCode()).isEqualTo(404);
            upstream.set(503);
            assertThat(get("/models").statusCode()).isEqualTo(502);
            upstream.set(200);
            delay.set(true);
            assertThat(get("/training/tasks").statusCode()).isEqualTo(504);
        } finally { delay.set(false); upstream.set(200); }
    }
    @Order(99) @Test void unavailablePythonHasExplicit503() throws Exception {
        python.stop(0);
        var response = get("/training/tasks");
        assertThat(response.statusCode()).isEqualTo(503);
        assertThat(response.body()).contains("\"data\":null").doesNotContain("演示已完成");
        var options = get("/training/options");
        assertThat(options.statusCode()).isEqualTo(503);
        assertThat(options.body()).contains("\"data\":null").doesNotContain("fixture_digits");
    }
}
