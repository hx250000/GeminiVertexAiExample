package org.example.vertexaiexample.common;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import tools.jackson.core.JacksonException;

@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception ex, Object body, HttpHeaders headers,
                                                              HttpStatusCode status, WebRequest request) {
        // 业务错误在抛出点记录，避免重复输出堆栈及上游响应内容。
        if (ex instanceof JacksonException parsing) {
            log.error("JSON 处理失败 status={} errorType={} source={} path={}", status.value(),
                    parsing.getClass().getSimpleName(), ExceptionLog.source(parsing), ExceptionLog.jsonPath(parsing));
        } else if (status.is5xxServerError() && !(ex instanceof BusinessException)) {
            log.error("请求处理失败 status={} source={}", status.value(), ExceptionLog.source(ex), ex);
        } else if (status.is4xxClientError() && !(ex instanceof ResponseStatusException)) {
            log.warn("请求校验失败 status={} errorType={} source={}",
                    status.value(), ex.getClass().getSimpleName(), ExceptionLog.source(ex));
        }
        String message = switch (ex) {
            case BusinessException business -> business.getReason();
            case MissingServletRequestParameterException missing -> "缺少请求参数 " + missing.getParameterName();
            case HttpMessageNotReadableException ignored -> "请求体为空或格式错误";
            case MethodArgumentNotValidException invalid when invalid.getFieldError() != null ->
                    invalid.getFieldError().getField() + " " + invalid.getFieldError().getDefaultMessage();
            default -> ApiResponse.defaultMessage(status.value());
        };
        HttpHeaders errorHeaders = HttpHeaders.copyOf(headers);
        errorHeaders.setContentType(MediaType.APPLICATION_JSON);
        return super.handleExceptionInternal(ex, ApiResponse.error(status, message), errorHeaders, status, request);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Object> handleUnexpectedException(Exception ex, WebRequest request) {
        return handleExceptionInternal(ex, null, new HttpHeaders(), HttpStatus.INTERNAL_SERVER_ERROR, request);
    }
}
