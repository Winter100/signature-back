package com.project.sign.sign;


import com.project.sign.security.ErrorResponse;
import com.project.sign.security.errors.ForbiddenException;
import com.project.sign.security.errors.NotFoundException;
import com.project.sign.sign.controller.SignController;
import com.project.sign.sign.service.SignService.SelfSignRequestException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.List;

@RestControllerAdvice(assignableTypes = SignController.class)
class SignExceptionHandler {

    @ExceptionHandler(SelfSignRequestException.class)
    public ProblemDetail selfSignRequest(SelfSignRequestException exception) {
        return exception.getBody();
    }

    @ExceptionHandler(NotFoundException.class)
    public ProblemDetail notFound(NotFoundException e){
        ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.NOT_FOUND);

        problem.setTitle("Not Found");
        problem.setProperty("message",e.getMessage());

        return problem;

    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ProblemDetail notValid(MethodArgumentNotValidException e){

        List<ErrorResponse.FieldError> errors =  e.getBindingResult()
                .getFieldErrors()
                .stream()
                .map(error->new ErrorResponse.FieldError(
                        error.getField(),
                        error.getDefaultMessage()
                ))
                .toList();

        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST,
                "입력값 검증에 실패 했습니다."
        );

        problem.setTitle("Validation Faild");

        problem.setProperty("errors", errors);

        return problem;
    }

    @ExceptionHandler(ForbiddenException.class)
    public ProblemDetail forbidden(ForbiddenException e){
        ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.FORBIDDEN);

        problem.setTitle("Forbidden");
        problem.setProperty("message", e.getMessage());

        return problem;
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ProblemDetail invalidParameter(MethodArgumentTypeMismatchException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
                "요청 파라미터 값이 올바르지 않습니다: " + exception.getName());
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ProblemDetail illegalArgument(IllegalArgumentException e){
        ProblemDetail problemDetail = ProblemDetail.forStatus(HttpStatus.NOT_FOUND);

        problemDetail.setTitle("Not Found Token");
        problemDetail.setProperty("message", e.getMessage());

        return problemDetail;
    }
}
