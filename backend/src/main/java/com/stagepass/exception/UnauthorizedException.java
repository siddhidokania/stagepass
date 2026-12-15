package com.stagepass.exception;

/** 401: bad credentials or a request that needs a signed-in user. */
public class UnauthorizedException extends RuntimeException {
    public UnauthorizedException(String message) {
        super(message);
    }
}
