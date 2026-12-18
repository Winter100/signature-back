package com.project.sign.auth;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(assignableTypes = {AuthController.class, GoogleAuthController.class})
class AuthExceptionHandler {

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ProblemDetail invalidFields(MethodArgumentNotValidException exception) {
        ProblemDetail problem = problem(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "요청 필드를 확인해 주세요.");
        problem.setProperty("errors", exception.getBindingResult().getFieldErrors().stream()
                .map(error -> new FieldViolation(error.getField(), error.getDefaultMessage()))
                .toList());
        return problem;
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ProblemDetail invalidBody() {
        return problem(HttpStatus.BAD_REQUEST, "INVALID_REQUEST_BODY", "요청 본문을 올바른 JSON으로 보내 주세요.");
    }

    @ExceptionHandler(BadCredentialsException.class)
    ProblemDetail invalidCredentials() {
        return problem(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "인증 정보가 올바르지 않습니다.");
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ProblemDetail duplicateMember(DataIntegrityViolationException exception) {
        if (!(exception instanceof DuplicateKeyException) && !isUniqueConstraintViolation(exception)) {
            throw exception;
        }
        return problem(HttpStatus.CONFLICT, "MEMBER_ALREADY_EXISTS", "이미 사용 중인 이메일입니다.");
    }

    static boolean isUniqueConstraintViolation(Throwable exception) {
        for (Throwable cause = exception.getCause(); cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation) {
                return violation.getKind() == ConstraintViolationException.ConstraintKind.UNIQUE
                        || "23505".equals(violation.getSQLState());
            }
        }
        return false;
    }

    private static ProblemDetail problem(HttpStatus status, String code, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setProperty("code", code);
        return problem;
    }

    record FieldViolation(String field, String message) {
    }
}
