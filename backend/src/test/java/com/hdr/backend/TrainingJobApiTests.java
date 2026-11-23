package com.hdr.backend;

import com.hdr.backend.dto.AuthData.*;
import com.jayway.jsonpath.JsonPath;
import com.sun.net.httpserver.HttpServer;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.*;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT, properties="app.db.path=target/training-api-users.db")
class TrainingJobApiTests extends AuthenticatedApiTest {
    static HttpServer python;
    static AtomicLong owner = new AtomicLong(999);
    static AtomicInteger upstream = new AtomicInteger(200);
    static AtomicReference<String> body = new AtomicReference<>("");
    static final String ID = "train_0123456789abcdef0123456789abcdef";
    @Value("${local.server.port}") int port;
    @DynamicPropertySource static void properties(DynamicPropertyRegistry registry) throws Exception {
        python=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        python.createContext("/training/jobs", exchange -> {
            String payload=new String(exchange.getRequestBody().readAllBytes(),StandardCharsets.UTF_8);
            if(exchange.getRequestMethod().equals("POST") && !payload.isEmpty()) {
                body.set(payload);
                try { owner.set(((Number)JsonPath.read(payload,"$.ownerId")).longValue()); } catch(Exception ignored) { /* snapshot body */ }
            }
            String row="{\"id\":\""+ID+"\",\"ownerId\":"+owner.get()+",\"ownerName\":\"fixture\",\"status\":\"RUNNING\",\"name\":\"fixture\",\"progress\":0,\"metrics\":[],\"logs\":[]}";
            String result=exchange.getRequestURI().getPath().equals("/training/jobs") && exchange.getRequestMethod().equals("GET") ? "["+row+"]" : row;
            if(upstream.get()!=200) result="{\"detail\":\"fixture error\"}";
            byte[] bytes=result.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type","application/json");
            exchange.sendResponseHeaders(upstream.get(),bytes.length);
            exchange.getResponseBody().write(bytes); exchange.close();
        });
        for(String prefix:new String[]{"/experiments","/models"}) python.createContext(prefix,exchange->{
            String row=prefix.equals("/models") ? "{\"id\":\"model-"+ID+"\",\"ownerId\":"+owner.get()+",\"active\":false}" :
                "{\"id\":\""+ID+"\",\"kind\":\"online\",\"ownerId\":"+owner.get()+",\"epochCount\":1}";
            String result=exchange.getRequestURI().getPath().equals(prefix)?"["+row+"]":row;
            byte[] bytes=result.getBytes(StandardCharsets.UTF_8); exchange.getResponseHeaders().set("Content-Type","application/json");
            exchange.sendResponseHeaders(200,bytes.length); exchange.getResponseBody().write(bytes);exchange.close();
        });
        python.start(); registry.add("model-service.base-url",()->"http://127.0.0.1:"+python.getAddress().getPort());
    }
    @AfterAll static void stop(){python.stop(0);}
    HttpResponse<String> send(String path,String bearer,String payload) throws Exception {
        var request=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/training/jobs"+path));
        if(bearer!=null) request.header("Authorization","Bearer "+bearer);
        if(payload!=null) request.header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(payload));
        return HttpClient.newHttpClient().send(request.build(),HttpResponse.BodyHandlers.ofString());
    }
    HttpResponse<String> read(String path,String bearer) throws Exception {
        return HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api"+path)).header("Authorization","Bearer "+bearer).build(),HttpResponse.BodyHandlers.ofString());
    }
    @Test void createsJobAndForwardsAuthenticatedOwnerAndErrors() throws Exception {
        var result=send("",token,"{\"datasetId\":\"mnist\",\"modelType\":\"lenet\",\"epochs\":1,\"batchSize\":64,\"learningRate\":0.001,\"optimizer\":\"adam\",\"scheduler\":\"none\",\"seed\":42}");
        assertThat(result.statusCode()).isEqualTo(202);
        assertThat(result.body()).contains("\"demo\":false",ID);
        assertThat(body.get()).contains("\"parameters\"","\"ownerId\"");
        assertThat(send("/"+ID,token,null).statusCode()).isEqualTo(200);
        assertThat(send("/"+ID+"/cancel",token,"{}").statusCode()).isEqualTo(200);
        try {upstream.set(409);assertThat(send("",token,"{}").statusCode()).isEqualTo(409);}
        finally{upstream.set(200);}
    }
    @Test void acceptsBlankBaseModelIdAndValidatesVisibleBaseModel() throws Exception {
        String parameters = "{\"datasetId\":\"mnist\",\"modelType\":\"lenet\",\"epochs\":1,\"batchSize\":64,\"learningRate\":0.001,\"optimizer\":\"adam\",\"scheduler\":\"none\",\"seed\":42,\"modelName\":\"lenet-emnist-testpause\",\"baseModelId\":\"\"}";
        assertThat(send("",token,parameters).statusCode()).isEqualTo(202);
        String visible = parameters.replace("\"baseModelId\":\"\"", "\"baseModelId\":\"model-" + ID + "\"");
        assertThat(send("",token,visible).statusCode()).isEqualTo(202);
        String unknown = parameters.replace("\"baseModelId\":\"\"", "\"baseModelId\":\"model-missing\"");
        assertThat(send("",token,unknown).statusCode()).isEqualTo(400);
    }
    @Test void savesSnapshotAndValidatesSource() throws Exception {
        assertThat(send("/"+ID+"/snapshots",token,"{\"source\":\"best\"}").statusCode()).isEqualTo(201);
        assertThat(send("/"+ID+"/snapshots",token,"{\"source\":\"current\"}").statusCode()).isEqualTo(201);
        assertThat(send("/"+ID+"/snapshots",token,"{\"source\":\"latest\"}").statusCode()).isEqualTo(400);
    }
    @Test void deletesSnapshotModelThroughPython() throws Exception {
        String snapshotId = "model-" + ID + "-snap1";
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/models/" + snapshotId))
            .DELETE().header("Authorization", "Bearer " + token);
        assertThat(HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(200);
    }
    @Test void requiresLoginAndRestrictsOtherUsersJobs() throws Exception {
        String username="training_"+System.nanoTime();
        auth.register(new RegisterRequest(username,"fixture-password",null));
        String ordinary=auth.login(new LoginRequest(username,"fixture-password")).token(); owner.set(999999);
        assertThat(send("",null,"{}").statusCode()).isEqualTo(401);
        assertThat(send("",ordinary,null).body()).contains("\"data\":[]");
        assertThat(send("/"+ID,ordinary,null).statusCode()).isEqualTo(403);
        assertThat(send("/"+ID+"/cancel",ordinary,"{}").statusCode()).isEqualTo(403);
        assertThat(read("/training/tasks",ordinary).body()).contains("\"data\":[]");
        assertThat(read("/training/tasks/"+ID,ordinary).statusCode()).isEqualTo(403);
        assertThat(read("/models",ordinary).body()).contains("\"data\":[]");
    }
}
