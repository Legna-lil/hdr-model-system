package com.hdr.backend.service;

import com.hdr.backend.dto.Prediction;
import com.hdr.backend.dto.SequencePrediction;
import com.hdr.backend.repository.ModelRepository;
import com.hdr.backend.repository.RecognitionRecordRepository;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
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
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

@Service
public class RecognitionService {
    private static final Logger log = LoggerFactory.getLogger(RecognitionService.class);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final TypeReference<List<SequencePrediction.Digit>> DIGITS = new TypeReference<>() {};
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

    public Prediction preview(MultipartFile file, long userId) {
        return doPredict(file, models.current(userId));
    }

    public SequencePrediction predictOrdered(List<MultipartFile> files, long userId, String clientType, String submissionId) {
        if (files.isEmpty() || files.size() > 8)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请按书写顺序提交 1–8 张单数字图片");
        if (submissionId != null) {
            if (!submissionId.matches("[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}"))
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "实时识别提交 ID 不合法");
            submissionId = submissionId.toLowerCase(Locale.ROOT);
            var existing = findOrderedSubmission(userId, submissionId);
            if (existing.isPresent()) return existing.get();
        }

        long started = System.currentTimeMillis();
        String selected = models.current(userId);
        var parts = new LinkedMultiValueMap<String, Object>();
        for (MultipartFile file : files) parts.add("files", png(file, 256 * 1024, "单张图片不能超过 256 KB"));
        parts.add("modelId", selected);
        var result = infer("/predict-ordered", parts, SequencePrediction.class, "单张图片不能超过 256 KB");
        if (result == null || !result.validOrdered(selected) || result.digits().size() != files.size())
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "实时数字串响应不合法");

        long recordId = 0;
        try {
            recordId = records.insertOrdered(userId, models.resolveModelId(selected), clientType, result.text(),
                JSON.writeValueAsString(result.digits()), result.meanConfidence(), System.currentTimeMillis() - started, submissionId);
            if (recordId == 0 && submissionId != null) {
                var existing = findOrderedSubmission(userId, submissionId);
                if (existing.isPresent()) return existing.get();
            }
        } catch (RuntimeException error) {
            log.warn("Ordered recognition history write failed: userId={}", userId, error);
        }
        return new SequencePrediction(result.text(), result.digits(), selected, recordId > 0, recordId > 0 ? recordId : null);
    }

    private Optional<SequencePrediction> findOrderedSubmission(long userId, String submissionId) {
        return records.findOrderedSubmission(userId, submissionId).map(saved ->
            new SequencePrediction(saved.text(), JSON.readValue(saved.details(), DIGITS), saved.modelId(), true, saved.id()));
    }

    public Prediction predict(MultipartFile file, long userId, String clientType) {
        String selected = models.current(userId);
        long started = System.currentTimeMillis();
        try {
            Prediction result = doPredict(file, selected);
            Long recordId = recordSuccess(userId, clientType, result, started);
            return new Prediction(result.prediction(), result.confidence(), result.probabilities(), result.modelId(),
                recordId != null, recordId);
        } catch (ResponseStatusException e) {
            recordFailure(userId, clientType, selected, started, String.valueOf(e.getStatusCode().value()));
            throw e;
        } catch (RuntimeException e) {
            recordFailure(userId, clientType, selected, started, "500");
            throw e;
        }
    }

    public SequencePrediction predictSequence(MultipartFile file, long userId, String clientType) {
        return predictSegmented(file, userId, clientType, false);
    }

    public SequencePrediction predictScattered(MultipartFile file, long userId, String clientType) {
        return predictSegmented(file, userId, clientType, true);
    }

    private SequencePrediction predictSegmented(MultipartFile file, long userId, String clientType, boolean scattered) {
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
            var result = client.post().uri(scattered ? "/predict-scattered" : "/predict-sequence")
                .contentType(MediaType.MULTIPART_FORM_DATA).body(parts).retrieve().body(SequencePrediction.class);
            if (result == null || !(scattered ? result.validScattered(selected) : result.valid(selected)))
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "分割识别响应不合法");
            boolean saved;
            long recordId = 0;
            try {
                String details = new tools.jackson.databind.ObjectMapper().writeValueAsString(result.digits());
                recordId = records.insertSequence(userId,models.resolveModelId(selected),clientType,result.text(),details,result.meanConfidence(),System.currentTimeMillis()-start,1,null);
                saved = recordId > 0;
            } catch (Exception error) { saved = false; log.warn("Sequence history write failed: userId={}",userId,error); }
            return new SequencePrediction(result.text(),result.digits(),selected,saved,recordId > 0 ? recordId : null);
        } catch (Exception error) {
            int code = error instanceof ResponseStatusException e ? e.getStatusCode().value() :
                error instanceof RestClientResponseException e ? (e.getStatusCode().value()==413?413:e.getStatusCode().is4xxClientError()?400:502) :
                error instanceof ResourceAccessException ? 503 : 502;
            try { records.insertSequence(userId,models.resolveModelId(selected),clientType,null,null,null,System.currentTimeMillis()-start,0,String.valueOf(code)); }
            catch (RuntimeException writeError) { log.warn("Sequence failure history write failed: userId={}",userId,writeError); }
            String message = scattered
                ? switch (code) {
                    case 400 -> "请提供包含 1–8 个分开的手写数字的清晰图片";
                    case 413 -> "图片不能超过 2 MB";
                    case 503 -> "无法连接 Python 模型服务或请求超时";
                    default -> "散布识别失败，请检查模型服务后重试";
                }
                : "数字串识别失败，请确认服务可用、单行书写1–8个数字并留有间隔";
            throw new ResponseStatusException(HttpStatus.valueOf(code), message);
        }
    }

    private Prediction doPredict(MultipartFile file, String selected) {
        var parts = new LinkedMultiValueMap<String, Object>();
        parts.add("file", png(file, 2 * 1024 * 1024, "图片不能超过 2 MB"));
        parts.add("modelId", selected);
        Prediction result = infer("/predict", parts, Prediction.class, "图片不能超过 2 MB");
        if (result == null || !result.valid() || !selected.equals(result.modelId()))
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "模型服务返回的数据格式不正确");
        return result;
    }

    private HttpEntity<ByteArrayResource> png(MultipartFile file, long limit, String sizeMessage) {
        if (file.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请上传非空 PNG 图片");
        if (file.getSize() > limit) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, sizeMessage);
        if (!MediaType.IMAGE_PNG_VALUE.equalsIgnoreCase(file.getContentType()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "仅支持 PNG 图片");
        try {
            var resource = new ByteArrayResource(file.getBytes()) {
                @Override public String getFilename() { return "digit.png"; }
            };
            var headers = new HttpHeaders();
            headers.setContentType(MediaType.IMAGE_PNG);
            return new HttpEntity<>(resource, headers);
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "无法读取上传图片");
        }
    }

    private <T> T infer(String path, LinkedMultiValueMap<String, Object> parts, Class<T> type, String sizeMessage) {
        try {
            return client.post().uri(path).contentType(MediaType.MULTIPART_FORM_DATA)
                .body(parts).retrieve().body(type);
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().value() == 413)
                throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, sizeMessage);
            if (e.getStatusCode().is4xxClientError())
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "图片为空白、格式损坏或尺寸不支持，请重新书写");
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "模型服务推理失败，请稍后重试");
        } catch (ResourceAccessException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "无法连接 Python 模型服务或请求超时，请确认 8000 服务已启动");
        } catch (RestClientException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "无法解析模型服务响应");
        }
    }

    /** Returns the stored record id, or null when the history row could not be written. */
    private Long recordSuccess(long userId, String clientType, Prediction result, long started) {
        try {
            long modelId = models.resolveModelId(result.modelId());
            long recordId = records.insert(userId, modelId, clientType, result.prediction(), result.confidence(),
                    probabilitiesJson(result.probabilities()), System.currentTimeMillis() - started, 1, null);
            return recordId > 0 ? recordId : null;
        } catch (RuntimeException error) {
            log.warn("Recognition history write failed: userId={}, modelId={}, clientType={}, success=true",
                    userId, result.modelId(), clientType, error);
            return null;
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
