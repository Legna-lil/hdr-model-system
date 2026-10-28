package com.hdr.backend.service;

import com.hdr.backend.dto.Prediction;
import java.io.IOException;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.*;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Service
public class RecognitionService {
    private final RestClient client;

    public RecognitionService(@Value("${model-service.base-url}") String baseUrl,
                              @Value("${model-service.connect-timeout-ms:2000}") int connectTimeout,
                              @Value("${model-service.read-timeout-ms:10000}") int readTimeout) {
        var httpClient = java.net.http.HttpClient.newBuilder().version(java.net.http.HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofMillis(connectTimeout)).build();
        var factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(Duration.ofMillis(readTimeout));
        client = RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
    }

    public Prediction predict(MultipartFile file) {
        if (file.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请上传非空 PNG 图片");
        if (file.getSize() > 2 * 1024 * 1024) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "图片不能超过 2 MB");
        if (!MediaType.IMAGE_PNG_VALUE.equalsIgnoreCase(file.getContentType()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "仅支持 PNG 图片");
        try {
            var resource = new ByteArrayResource(file.getBytes()) {
                @Override public String getFilename() { return "digit.png"; }
            };
            var headers = new HttpHeaders();
            headers.setContentType(MediaType.IMAGE_PNG);
            var parts = new LinkedMultiValueMap<String, Object>();
            parts.add("file", new HttpEntity<>(resource, headers));
            Prediction result = client.post().uri("/predict").contentType(MediaType.MULTIPART_FORM_DATA)
                .body(parts).retrieve().body(Prediction.class);
            if (result == null || !result.valid())
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "模型服务返回的数据格式不正确");
            return result;
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().value() == 413)
                throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "图片不能超过 2 MB");
            if (e.getStatusCode().is4xxClientError())
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "图片为空白、格式损坏或尺寸不支持，请重新书写");
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "模型服务推理失败，请稍后重试");
        } catch (ResourceAccessException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "无法连接 Python 模型服务或请求超时，请确认 8000 服务已启动");
        } catch (RestClientException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "无法解析模型服务响应");
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "无法读取上传图片");
        }
    }
}
