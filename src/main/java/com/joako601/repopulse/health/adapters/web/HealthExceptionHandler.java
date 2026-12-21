package com.joako601.repopulse.health.adapters.web;

import com.joako601.repopulse.github.GitHubRateLimitedException;
import com.joako601.repopulse.health.application.RepositoryNotFoundException;
import com.joako601.repopulse.shared.RequestedPeriod.InvalidPeriodException;
import java.time.Clock;
import java.time.Duration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(assignableTypes = HealthController.class)
class HealthExceptionHandler {

    private final Clock clock;

    HealthExceptionHandler(Clock clock) {
        this.clock = clock;
    }

    @ExceptionHandler
    ProblemDetail invalidPeriod(InvalidPeriodException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
    }

    @ExceptionHandler
    ProblemDetail repositoryNotFound(RepositoryNotFoundException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> rateLimited(GitHubRateLimitedException e) {
        long seconds = Math.max(1, Duration.between(clock.instant(), e.retryAfter()).toSeconds());
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(seconds))
                .body(ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, "GitHub rate limit reached"));
    }
}
