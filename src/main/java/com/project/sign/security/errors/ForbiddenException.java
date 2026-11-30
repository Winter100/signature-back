package com.project.sign.security.errors;

public class ForbiddenException extends RuntimeException {

    public ForbiddenException (String message) {
        super(message);
    }
}
