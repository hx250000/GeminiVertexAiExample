package org.example.vertexaiexample.common;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** 仅用于可直接展示给客户端的业务错误。 */
public class BusinessException extends ResponseStatusException {

    public BusinessException(String message) {
        this(HttpStatus.BAD_REQUEST, message);
    }

    public BusinessException(HttpStatus status, String message) {
        super(status, message);
    }

    public BusinessException(HttpStatus status, String message, Throwable cause) {
        super(status, message, cause);
    }
}
