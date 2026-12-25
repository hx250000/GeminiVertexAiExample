package org.example.vertexaiexample.common;

import org.slf4j.Logger;
import tools.jackson.core.JacksonException;

import java.util.function.Supplier;

public final class ExceptionLog {
    private ExceptionLog() {}

    public static String source(Throwable error) {
        StackTraceElement[] frames = error.getStackTrace();
        return frames.length == 0 ? "unknown" : frames[0].toString();
    }

    // Spring Assert 仅在校验失败时调用消息提供器。
    public static Supplier<String> validation(Logger log, String message) {
        return () -> {
            log.warn("参数校验失败 errorType=IllegalArgumentException reason={}", message);
            return message;
        };
    }

    // 仅记录字段和下标，Jackson 的原始异常消息可能包含模型返回的正文。
    public static String jsonPath(JacksonException error) {
        StringBuilder path = new StringBuilder("$");
        for (var ref : error.getPath()) {
            if (ref.getPropertyName() != null) {
                path.append('.').append(safeToken(ref.getPropertyName()));
            } else if (ref.getIndex() >= 0) {
                path.append('[').append(ref.getIndex()).append(']');
            }
        }
        return path.toString();
    }

    // 避免把超长内容或换行写入日志。
    public static String safeToken(String value) {
        return value == null || value.matches("[a-zA-Z0-9.+_/-]{1,80}") ? value : "<invalid>";
    }
}
