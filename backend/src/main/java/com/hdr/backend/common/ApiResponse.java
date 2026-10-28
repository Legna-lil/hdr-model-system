package com.hdr.backend.common;
public record ApiResponse<T>(int code, String message, boolean demo, T data) {
 public static <T> ApiResponse<T> ok(T data) { return new ApiResponse<>(200,"演示数据，仅用于第一阶段联调",true,data); }
}
