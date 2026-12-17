package com.joako601.repopulse.ingestion.application;

/**
 * The {@code X-Hub-Signature-256} header is missing or does not match the payload.
 */
public class InvalidWebhookSignatureException extends RuntimeException {

    public InvalidWebhookSignatureException() {
        super("Webhook signature is missing or invalid");
    }
}
