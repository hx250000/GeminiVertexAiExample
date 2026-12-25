package org.example.vertexaiexample.common;

import org.springframework.core.MethodParameter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.StringHttpMessageConverter;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;
import tools.jackson.databind.json.JsonMapper;

@RestControllerAdvice(basePackages = "org.example.vertexaiexample.controller")
public class ApiResponseAdvice implements ResponseBodyAdvice<Object> {

    private final JsonMapper jsonMapper;

    public ApiResponseAdvice(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    @Override
    public boolean supports(MethodParameter returnType, Class<? extends HttpMessageConverter<?>> converterType) {
        return JacksonJsonHttpMessageConverter.class.isAssignableFrom(converterType)
                || StringHttpMessageConverter.class.isAssignableFrom(converterType);
    }

    @Override
    public Object beforeBodyWrite(Object body, MethodParameter returnType, MediaType contentType,
                                  Class<? extends HttpMessageConverter<?>> converterType,
                                  ServerHttpRequest request, ServerHttpResponse response) {
        int status = ((ServletServerHttpResponse) response).getServletResponse().getStatus();
        if (status == 204 || status == 205 || status / 100 == 3
                || response.getHeaders().containsHeader(HttpHeaders.CONTENT_DISPOSITION)
                || !(MediaType.APPLICATION_JSON.includes(contentType) || MediaType.TEXT_PLAIN.includes(contentType))) {
            return body;
        }

        if (body instanceof ApiResponse<?> wrapped) {
            if (status == 200) {
                response.setStatusCode(HttpStatusCode.valueOf(wrapped.code()));
                return wrapped;
            }
            return new ApiResponse<>(status, wrapped.message(), wrapped.data());
        }

        var result = new ApiResponse<>(status, ApiResponse.defaultMessage(status), body);
        response.getHeaders().remove(HttpHeaders.CONTENT_LENGTH);
        // Spring MVC 已为字符串选择了只接受 String 的转换器。
        if (StringHttpMessageConverter.class.isAssignableFrom(converterType)) {
            response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
            return jsonMapper.writeValueAsString(result);
        }
        return result;
    }
}
