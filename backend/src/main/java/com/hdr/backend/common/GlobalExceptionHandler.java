package com.hdr.backend.common;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.ResponseEntity;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
@RestControllerAdvice
public class GlobalExceptionHandler {
 @ExceptionHandler(ResponseStatusException.class)
 ResponseEntity<ApiResponse<Void>> status(ResponseStatusException e) { return ResponseEntity.status(e.getStatusCode()).body(new ApiResponse<>(e.getStatusCode().value(),e.getReason(),false,null)); }
 @ExceptionHandler({MethodArgumentTypeMismatchException.class,IllegalArgumentException.class})
 ResponseEntity<ApiResponse<Void>> invalid(Exception e) { return ResponseEntity.badRequest().body(new ApiResponse<>(400,"请求参数不合法",false,null)); }
 @ExceptionHandler(org.springframework.web.multipart.MaxUploadSizeExceededException.class)
 ResponseEntity<ApiResponse<Void>> tooLarge(HttpServletRequest request) {
  String message = request.getServletPath().equals("/api/training/datasets") ? "ZIP 文件不能超过 10 MiB" : "图片不能超过 2 MB";
  return ResponseEntity.status(413).body(new ApiResponse<>(413,message,false,null));
 }
 @ExceptionHandler({org.springframework.web.multipart.support.MissingServletRequestPartException.class, org.springframework.web.bind.MissingServletRequestParameterException.class, org.springframework.web.multipart.MultipartException.class})
 ResponseEntity<ApiResponse<Void>> missingFile(HttpServletRequest request) {
  String message = request.getServletPath().equals("/api/training/datasets") ? "请使用 multipart/form-data 提交 file ZIP 文件和 name 数据集名称" : "请使用 multipart/form-data 上传 file 图片字段";
  return ResponseEntity.badRequest().body(new ApiResponse<>(400,message,false,null));
 }
 @ExceptionHandler(org.springframework.web.HttpMediaTypeNotSupportedException.class)
 ResponseEntity<ApiResponse<Void>> unsupported(Exception e) { return ResponseEntity.status(415).body(new ApiResponse<>(415,"请求 Content-Type 不支持，请按接口要求提交",false,null)); }
 @ExceptionHandler(org.springframework.http.converter.HttpMessageNotReadableException.class)
 ResponseEntity<ApiResponse<Void>> malformed(Exception e) { return ResponseEntity.badRequest().body(new ApiResponse<>(400,"请求 JSON 格式错误或请求体为空",false,null)); }
 @ExceptionHandler(org.springframework.web.servlet.resource.NoResourceFoundException.class)
 ResponseEntity<ApiResponse<Void>> notFound(Exception e) { return ResponseEntity.status(404).body(new ApiResponse<>(404,"接口不存在或路径错误",false,null)); }
 @ExceptionHandler(Exception.class)
 ResponseEntity<ApiResponse<Void>> unexpected(Exception e) { return ResponseEntity.internalServerError().body(new ApiResponse<>(500,"服务器内部错误，请稍后重试",false,null)); }
}
