package com.joako601.repopulse.ingestion.application;

/**
 * A correctly signed delivery that cannot be stored: invalid headers or a body that is not JSON.
 */
public class MalformedWebhookException extends RuntimeException {

    public MalformedWebhookException(String message, Throwable cause) {
        super(message, cause);
    }
}
