package com.stagepass.exception;

/** 409 for business-rule conflicts such as a duplicate email or an already-cancelled booking. */
public class ConflictException extends RuntimeException {

    private final String reason;

    public ConflictException(String message, String reason) {
        super(message);
        this.reason = reason;
    }

    public String getReason() {
        return reason;
    }
}
