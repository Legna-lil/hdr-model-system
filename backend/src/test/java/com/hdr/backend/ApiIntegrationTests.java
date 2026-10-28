package com.hdr.backend;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.beans.factory.annotation.Value;
import java.net.URI;
import java.net.http.*;
import static org.assertj.core.api.Assertions.assertThat;
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ApiIntegrationTests {
 @Value("${local.server.port}") int port;
 private HttpResponse<String> get(String path) throws Exception { return HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://localhost:"+port+path)).build(), HttpResponse.BodyHandlers.ofString()); }
 @Test void readEndpointsReturnDemoEnvelope() throws Exception { for (String path : new String[]{"/health","/dashboard/summary","/models","/training/tasks","/training/tasks/1","/users","/statistics/summary"}) { var response=get("/api"+path); assertThat(response.statusCode()).isEqualTo(200); assertThat(response.body()).contains("\"code\":200", "\"data\":"); } }
 @Test void invalidAndMissingTasksHaveStructuredErrors() throws Exception { assertThat(get("/api/training/tasks/0").statusCode()).isEqualTo(400); assertThat(get("/api/training/tasks/999").statusCode()).isEqualTo(404); assertThat(get("/api/training/tasks/abc").statusCode()).isEqualTo(400); }
}
