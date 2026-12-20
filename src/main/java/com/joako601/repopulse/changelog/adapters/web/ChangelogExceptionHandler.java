package com.joako601.repopulse.changelog.adapters.web;

import com.joako601.repopulse.changelog.application.RepositoryNotFoundException;
import com.joako601.repopulse.github.GitHubApiException;
import com.joako601.repopulse.github.GitHubRateLimitedException;
import java.time.Clock;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(assignableTypes = ChangelogController.class)
class ChangelogExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ChangelogExceptionHandler.class);

    private final Clock clock;

    ChangelogExceptionHandler(Clock clock) {
        this.clock = clock;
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

    @ExceptionHandler
    ProblemDetail gitHubFailed(GitHubApiException e) {
        log.warn("GitHub could not answer a changelog request: {}", e.getMessage());
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_GATEWAY, e.statusCode() == 403
                ? "GitHub denied access: the App needs the Contents permission on this repository"
                : "GitHub could not answer");
    }
}
