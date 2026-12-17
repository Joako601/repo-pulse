package com.joako601.repopulse.ingestion.adapters.web;

import com.joako601.repopulse.ingestion.application.InvalidWebhookSignatureException;
import com.joako601.repopulse.ingestion.application.MalformedWebhookException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Maps webhook failures to RFC 9457 problem details. Messages are generic on purpose: callers that
 * fail authentication learn nothing about why.
 */
@RestControllerAdvice(assignableTypes = GitHubWebhookController.class)
class WebhookExceptionHandler {

    @ExceptionHandler
    ProblemDetail invalidSignature(InvalidWebhookSignatureException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, e.getMessage());
    }

    @ExceptionHandler
    ProblemDetail malformed(MalformedWebhookException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
    }

    @ExceptionHandler
    ProblemDetail tooLarge(WebhookPayloadTooLargeException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONTENT_TOO_LARGE, e.getMessage());
    }
}
