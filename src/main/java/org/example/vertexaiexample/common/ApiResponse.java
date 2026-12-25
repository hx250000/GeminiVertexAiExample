package org.example.vertexaiexample.common;

import org.springframework.http.HttpStatusCode;

public record ApiResponse<T>(int code, String message, T data) {

    public static <T> ApiResponse<T> success(T data) {
        return new ApiResponse<>(200, defaultMessage(200), data);
    }

    public static ApiResponse<Void> error(HttpStatusCode status, String message) {
        return new ApiResponse<>(status.value(), message, null);
    }

    static String defaultMessage(int code) {
        if (code < 400) {
            return "请求成功";
        }
        return switch (code) {
            case 400 -> "请求参数错误";
            case 401 -> "请先登录";
            case 403 -> "没有访问权限";
            case 404 -> "请求的资源不存在";
            case 405 -> "不支持该请求方法";
            case 406 -> "不支持所请求的响应格式";
            case 413 -> "请求内容过大";
            case 415 -> "不支持该请求内容类型";
            case 429 -> "请求过于频繁，请稍后重试";
            case 503 -> "服务暂时不可用";
            default -> code >= 500 ? "服务器内部错误" : "请求失败";
        };
    }
}
