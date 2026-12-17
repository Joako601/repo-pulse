package com.joako601.repopulse.ingestion.application;

/**
 * A stored payload lacks fields required to build its domain event. Retrying cannot fix it, so the
 * worker fails the inbox row permanently instead of backing off.
 */
public class InvalidWebhookPayloadException extends RuntimeException {

    public InvalidWebhookPayloadException(String message) {
        super(message);
    }

    public InvalidWebhookPayloadException(String message, Throwable cause) {
        super(message, cause);
    }
}
