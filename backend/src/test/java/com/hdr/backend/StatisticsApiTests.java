package com.hdr.backend;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.beans.factory.annotation.Value;
import java.net.URI;
import java.net.http.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import com.jayway.jsonpath.JsonPath;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties="app.db.path=target/statistics-tests.db")
class StatisticsApiTests extends AuthenticatedApiTest {
    @Value("${local.server.port}") int port;
    private HttpResponse<String> summary(String bearer) throws Exception {
        var builder=HttpRequest.newBuilder(URI.create("http://localhost:"+port+"/api/statistics/summary"));
        if (bearer!=null) builder.header("Authorization","Bearer "+bearer);
        return HttpClient.newHttpClient().send(builder.build(),HttpResponse.BodyHandlers.ofString());
    }
    @Test void emptyHistoryReturnsRealZerosAndRequiresLogin() throws Exception {
        assertThat(summary(null).statusCode()).isEqualTo(401);
        var response=summary(token);
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat((Boolean)JsonPath.read(response.body(),"$.demo")).isFalse();
        assertThat((java.util.List<Integer>)JsonPath.read(response.body(),"$.data.recognitionTrend")).containsExactly(0,0,0,0,0,0,0);
        assertThat((java.util.List<?>)JsonPath.read(response.body(),"$.data.modelUsage")).isEmpty();
    }
    @Test void aggregatesOnlyOwnWindowAndCountsSequenceDigitsSeparately() throws Exception {
        long uid=auth.authenticate("Bearer "+token).id();
        var other=auth.register(new com.hdr.backend.dto.AuthData.RegisterRequest("stats_"+System.nanoTime(),"fixture-password",null));
        jdbc.update("INSERT OR IGNORE INTO model(name,version,architecture,dataset_id) VALUES('stats-fixture','stats-fixture','lenet','mnist')");
        long mid=jdbc.queryForObject("SELECT id FROM model WHERE version='stats-fixture'",Long.class);
        var day=LocalDate.now(ZoneId.of("Asia/Shanghai"));
        var start=day.minusDays(6).atStartOfDay(ZoneId.of("Asia/Shanghai")).withZoneSameInstant(ZoneOffset.UTC);
        var format=DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
        String sql="INSERT INTO recognition_record(user_id,model_id,client_type,predicted_digit,predicted_text,success,latency_ms,created_at) VALUES(?,?,'WEB',?,?,?,1,?)";
        jdbc.update(sql,uid,mid,7,null,1,start.format(format));
        jdbc.update(sql,uid,mid,null,"00127",1,start.plusDays(1).format(format));
        jdbc.update(sql,uid,mid,null,null,0,start.plusDays(2).format(format));
        jdbc.update(sql,other.id(),mid,9,null,1,start.format(format));
        jdbc.update(sql,uid,mid,9,null,1,start.minusSeconds(1).format(format));
        jdbc.update(sql,uid,mid,9,null,1,start.plusDays(7).format(format));
        var response=summary(token);
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat((java.util.List<Integer>)JsonPath.read(response.body(),"$.data.recognitionTrend")).containsExactly(1,1,1,0,0,0,0);
        assertThat((java.util.List<Integer>)JsonPath.read(response.body(),"$.data.digitDistribution")).containsExactly(2,1,1,0,0,0,0,2,0,0);
        assertThat((Integer)JsonPath.read(response.body(),"$.data.successCount")).isEqualTo(2);
        assertThat((Integer)JsonPath.read(response.body(),"$.data.failureCount")).isEqualTo(1);
        assertThat((java.util.List<Integer>)JsonPath.read(response.body(),"$.data.modelUsage")).containsExactly(2);
        var request=HttpRequest.newBuilder(URI.create("http://localhost:"+port+"/api/recognition/records"))
            .header("Authorization","Bearer "+token).DELETE().build();
        assertThat(HttpClient.newHttpClient().send(request,HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(200);
        assertThat((java.util.List<Integer>)JsonPath.read(summary(token).body(),"$.data.digitDistribution")).containsOnly(0);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM recognition_record WHERE user_id=?",Integer.class,other.id())).isEqualTo(1);
    }
}
