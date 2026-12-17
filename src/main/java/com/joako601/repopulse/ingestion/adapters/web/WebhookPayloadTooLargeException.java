package com.joako601.repopulse.ingestion.adapters.web;

class WebhookPayloadTooLargeException extends RuntimeException {

    WebhookPayloadTooLargeException(long maxBytes) {
        super("Webhook payload exceeds the maximum of " + maxBytes + " bytes");
    }
}
