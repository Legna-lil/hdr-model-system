package com.hdr.backend.service;

import com.hdr.backend.dto.Prediction;
import com.hdr.backend.repository.ModelRepository;
import com.hdr.backend.repository.RecognitionRecordRepository;
import java.io.IOException;
import java.time.Duration;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.*;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Service
public class RecognitionService {
    private static final Logger log = LoggerFactory.getLogger(RecognitionService.class);
    private final RestClient client;
    private final RecognitionRecordRepository records;
    private final ModelRepository models;

    public RecognitionService(@Value("${model-service.base-url}") String baseUrl,
                              @Value("${model-service.connect-timeout-ms:2000}") int connectTimeout,
                              @Value("${model-service.read-timeout-ms:10000}") int readTimeout,
                              RecognitionRecordRepository records,
                              ModelRepository models) {
        var httpClient = java.net.http.HttpClient.newBuilder().version(java.net.http.HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofMillis(connectTimeout)).build();
        var factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(Duration.ofMillis(readTimeout));
        client = RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
        this.records = records;
        this.models = models;
    }

    public Prediction predict(MultipartFile file, long userId, String clientType) {
        String selected = models.current(userId);
        long started = System.currentTimeMillis();
        try {
            Prediction result = doPredict(file, selected);
            boolean saved = recordSuccess(userId, clientType, result, started);
            return new Prediction(result.prediction(), result.confidence(), result.probabilities(), result.modelId(), saved);
        } catch (ResponseStatusException e) {
            recordFailure(userId, clientType, selected, started, String.valueOf(e.getStatusCode().value()));
            throw e;
        } catch (RuntimeException e) {
            recordFailure(userId, clientType, selected, started, "500");
            throw e;
        }
    }

    public com.hdr.backend.dto.SequencePrediction predictSequence(MultipartFile file, long userId, String clientType) {
        String selected = models.current(userId);
        long start = System.currentTimeMillis();
        try {
            if (file.getSize()>2*1024*1024) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE,"图片不能超过2 MB");
            if (file.isEmpty() || !MediaType.IMAGE_PNG_VALUE.equalsIgnoreCase(file.getContentType()))
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"请上传非空PNG图片");
            var resource = new ByteArrayResource(file.getBytes()) { @Override public String getFilename() { return "digits.png"; } };
            var parts = new LinkedMultiValueMap<String,Object>();
            var headers = new HttpHeaders(); headers.setContentType(MediaType.IMAGE_PNG);
            parts.add("file",new HttpEntity<>(resource,headers)); parts.add("modelId",selected);
            var result = client.post().uri("/predict-sequence").contentType(MediaType.MULTIPART_FORM_DATA).body(parts)
                .retrieve().body(com.hdr.backend.dto.SequencePrediction.class);
            if (result==null || !result.valid(selected)) throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"数字串响应不合法");
            boolean saved = false;
            try {
                String details = new tools.jackson.databind.ObjectMapper().writeValueAsString(result.digits());
                records.insertSequence(userId,models.resolveModelId(selected),clientType,result.text(),details,result.meanConfidence(),System.currentTimeMillis()-start,1,null);
                saved=true;
            } catch (Exception error) { log.warn("Sequence history write failed: userId={}",userId,error); }
            return new com.hdr.backend.dto.SequencePrediction(result.text(),result.digits(),selected,saved);
        } catch (Exception error) {
            int code = error instanceof ResponseStatusException e ? e.getStatusCode().value() :
                error instanceof RestClientResponseException e ? (e.getStatusCode().value()==413?413:e.getStatusCode().is4xxClientError()?400:502) :
                error instanceof ResourceAccessException ? 503 : 502;
            try { records.insertSequence(userId,models.resolveModelId(selected),clientType,null,null,null,System.currentTimeMillis()-start,0,String.valueOf(code)); }
            catch (RuntimeException writeError) { log.warn("Sequence failure history write failed: userId={}",userId,writeError); }
            throw new ResponseStatusException(HttpStatus.valueOf(code),"数字串识别失败，请确认服务可用、单行书写1–8个数字并留有间隔");
        }
    }

    private Prediction doPredict(MultipartFile file, String selected) {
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
            parts.add("modelId", selected);
            Prediction result = client.post().uri("/predict").contentType(MediaType.MULTIPART_FORM_DATA)
                .body(parts).retrieve().body(Prediction.class);
            if (result == null || !result.valid() || !selected.equals(result.modelId()))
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

    private boolean recordSuccess(long userId, String clientType, Prediction result, long started) {
        try {
            long modelId = models.resolveModelId(result.modelId());
            records.insert(userId, modelId, clientType, result.prediction(), result.confidence(),
                    probabilitiesJson(result.probabilities()), System.currentTimeMillis() - started, 1, null);
            return true;
        } catch (RuntimeException error) {
            log.warn("Recognition history write failed: userId={}, modelId={}, clientType={}, success=true",
                    userId, result.modelId(), clientType, error);
            return false;
        }
    }

    private void recordFailure(long userId, String clientType, String selected, long started, String errorCode) {
        try {
            long modelId = models.resolveModelId(selected);
            records.insert(userId, modelId, clientType, null, null, null, System.currentTimeMillis() - started, 0, errorCode);
        } catch (RuntimeException error) {
            log.warn("Recognition history write failed: userId={}, clientType={}, success=false, errorCode={}",
                    userId, clientType, errorCode, error);
        }
    }

    private String probabilitiesJson(java.util.List<Double> probabilities) {
        return "[" + probabilities.stream().map(String::valueOf).collect(Collectors.joining(",")) + "]";
    }
}
