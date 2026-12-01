package com.hdr.backend.service;

import com.hdr.backend.dto.AuthData.AuthUserInfo;
import com.hdr.backend.dto.DatasetAdminData.*;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

/**
 * Admin-only management of uploaded datasets: proxy the Python dataset store and keep the
 * 0–9 image folders, split counters and rebuild rules in one place.
 */
@Service
public class DatasetAdminService {
    private static final Pattern DATASET_ID = Pattern.compile("custom_[0-9a-f]{32}");
    private static final Pattern IMAGE_NAME = Pattern.compile("[0-9a-f]{16}\\.png");
    private static final int MAX_FILES = 20;
    private static final long MAX_FILE_BYTES = 2L * 1024 * 1024;
    private static final long MAX_TOTAL_BYTES = 16L * 1024 * 1024;
    private static final int MAX_PAGE_SIZE = 200;
    private static final int MAX_NAMES = 200;

    private final RestClient client;
    private final RestClient uploadClient;

    public DatasetAdminService(@Value("${model-service.base-url}") String baseUrl,
                               @Value("${model-service.connect-timeout-ms:2000}") int connectTimeout,
                               @Value("${model-service.read-timeout-ms:10000}") int readTimeout) {
        var http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofMillis(connectTimeout)).build();
        var factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(Duration.ofMillis(readTimeout));
        client = RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
        var uploadFactory = new JdkClientHttpRequestFactory(http);
        uploadFactory.setReadTimeout(Duration.ofSeconds(120));
        uploadClient = client.mutate().requestFactory(uploadFactory).build();
    }

    private void requireAdmin(AuthUserInfo user) {
        if (!"ADMIN".equals(user.role()))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "仅管理员可管理自定义数据集");
    }

    private void requireDatasetId(String id) {
        if (id == null || !DATASET_ID.matcher(id).matches())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "数据集 ID 不合法");
    }

    private String requireSplit(String split) {
        if (!"train".equals(split) && !"test".equals(split))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "划分必须是 train 或 test");
        return split;
    }

    private <T> T execute(RuntimeException error) {
        if (error instanceof RestClientResponseException upstream) {
            int code = upstream.getStatusCode().value();
            if (code == 400 || code == 404 || code == 413) {
                String message = code == 404 ? "数据集不存在" : code == 413 ? "图片或数据集超过大小限制" : "数据集操作不合法";
                try {
                    var body = upstream.getResponseBodyAs(Map.class);
                    if (body != null && body.get("detail") instanceof String detail
                            && !detail.isBlank() && detail.length() <= 500)
                        message = detail;
                } catch (RestClientException ignored) { /* Keep the bounded generic message. */ }
                throw new ResponseStatusException(HttpStatus.valueOf(code), message);
            }
            if (code == 422) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "数据集操作参数不合法");
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Python 数据集管理服务处理失败");
        }
        if (error instanceof ResourceAccessException)
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "无法连接 Python 数据集服务或请求超时");
        throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Python 数据集管理响应格式错误");
    }

    public List<DatasetSummary> list(AuthUserInfo user) {
        requireAdmin(user);
        try {
            var result = client.get().uri("/admin/datasets").retrieve().body(DatasetSummary[].class);
            return result == null ? List.of() : List.of(result);
        } catch (RestClientException error) {
            execute(error);
            return List.of();
        }
    }

    public DatasetSummary create(AuthUserInfo user, String name) {
        requireAdmin(user);
        String trimmed = name == null ? "" : name.trim();
        if (trimmed.isEmpty() || trimmed.length() > 64 || trimmed.chars().anyMatch(Character::isISOControl))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "数据集名称须为 1–64 字符，不能包含控制字符");
        try {
            var result = client.post().uri("/admin/datasets")
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("name", trimmed, "ownerId", user.id()))
                .retrieve().body(DatasetSummary.class);
            if (result == null) throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Python 数据集管理返回空响应");
            return result;
        } catch (RestClientException error) {
            execute(error);
            return null;
        }
    }

    public ImagePage images(AuthUserInfo user, String id, String split, int page, int size, String label) {
        requireAdmin(user);
        requireDatasetId(id);
        requireSplit(split);
        if (page < 1) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "page 必须 ≥ 1");
        if (size < 1 || size > MAX_PAGE_SIZE)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "size 必须为 1–" + MAX_PAGE_SIZE);
        String filter = label == null || label.isBlank() ? "all" : label;
        if (!"all".equals(filter) && !filter.matches("[0-9]"))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "label 必须是 0–9 或 all");
        try {
            var result = client.get()
                .uri(uri -> uri.path("/admin/datasets/{id}/images").queryParam("split", split)
                    .queryParam("page", page).queryParam("size", size).queryParam("label", filter)
                    .build(id))
                .retrieve().body(ImagePage.class);
            if (result == null) throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Python 数据集管理返回空响应");
            return result;
        } catch (RestClientException error) {
            execute(error);
            return null;
        }
    }

    public UploadResult upload(AuthUserInfo user, String id, String split, int label, List<MultipartFile> files) {
        requireAdmin(user);
        requireDatasetId(id);
        requireSplit(split);
        if (label < 0 || label > 9)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "label 必须是 0–9");
        if (files == null || files.isEmpty())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请至少选择一张图片");
        if (files.size() > MAX_FILES)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "一次最多添加 " + MAX_FILES + " 张图片");
        long total = 0;
        for (MultipartFile file : files) {
            if (file.isEmpty())
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "图片文件不能为空");
            if (file.getSize() > MAX_FILE_BYTES)
                throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "单张图片不能超过 2 MiB");
            total += file.getSize();
            String type = Objects.toString(file.getContentType(), "");
            if (!"image/png".equals(type))
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "仅支持 28×28 灰度 PNG 图片");
        }
        if (total > MAX_TOTAL_BYTES)
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "一次上传的图片总量不能超过 16 MiB");

        var parts = new LinkedMultiValueMap<String, Object>();
        parts.add("split", split);
        parts.add("label", Integer.toString(label));
        for (MultipartFile file : files) {
            var headers = new HttpHeaders();
            headers.setContentType(MediaType.parseMediaType(file.getContentType()));
            parts.add("files", new HttpEntity<>(file.getResource(), headers));
        }
        try {
            var result = uploadClient.post().uri("/admin/datasets/{id}/images", id)
                .contentType(MediaType.MULTIPART_FORM_DATA).body(parts).retrieve().body(UploadResult.class);
            if (result == null) throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Python 数据集管理返回空响应");
            return result;
        } catch (RestClientException error) {
            execute(error);
            return null;
        }
    }

    public DeleteResult delete(AuthUserInfo user, String id, DeleteImagesRequest request) {
        requireAdmin(user);
        requireDatasetId(id);
        if (request == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "缺少要删除的图片");
        String split = requireSplit(request.split() == null ? "train" : request.split());
        List<String> names = request.names();
        if (names == null || names.isEmpty())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择要删除的图片");
        if (names.size() > MAX_NAMES)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "一次最多删除 " + MAX_NAMES + " 张图片");
        for (String name : names) {
            if (name == null || !IMAGE_NAME.matcher(name).matches())
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "图片名称不合法");
        }
        try {
            var result = client.method(HttpMethod.DELETE).uri("/admin/datasets/{id}/images", id)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("split", split, "names", names))
                .retrieve().body(DeleteResult.class);
            if (result == null) throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Python 数据集管理返回空响应");
            return result;
        } catch (RestClientException error) {
            execute(error);
            return null;
        }
    }
}
