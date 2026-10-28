package com.hdr.backend.common;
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
 @ExceptionHandler(Exception.class)
 ResponseEntity<ApiResponse<Void>> unexpected(Exception e) { return ResponseEntity.internalServerError().body(new ApiResponse<>(500,"服务器内部错误，请稍后重试",false,null)); }
}
