package com.joako601.repopulse.metrics.adapters.web;

import com.joako601.repopulse.metrics.adapters.web.RequestedPeriod.InvalidPeriodException;
import com.joako601.repopulse.metrics.application.RepositoryNotFoundException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(assignableTypes = MetricsController.class)
class MetricsExceptionHandler {

    @ExceptionHandler
    ProblemDetail invalidPeriod(InvalidPeriodException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
    }

    @ExceptionHandler
    ProblemDetail repositoryNotFound(RepositoryNotFoundException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
    }
}
