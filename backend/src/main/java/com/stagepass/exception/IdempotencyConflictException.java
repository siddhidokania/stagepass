package com.stagepass.exception;

import org.springframework.http.HttpStatus;
import lombok.Getter;

/**
 * Raised when an Idempotency-Key is reused with a different payload (422) or while the
 * original request with the same key is still being processed (409).
 */
@Getter
public class IdempotencyConflictException extends RuntimeException {

    private final HttpStatus status;

    public IdempotencyConflictException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }
}
