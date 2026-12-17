package com.joako601.repopulse.ingestion.domain;

import java.util.Objects;

/**
 * A webhook delivery whose signature has been verified, ready to be stored in the inbox.
 *
 * @param deliveryId     {@code X-GitHub-Delivery}; idempotency key
 * @param eventType      {@code X-GitHub-Event}, e.g. {@code pull_request}
 * @param action         payload {@code action} field, if the event has one
 * @param installationId payload {@code installation.id}, if present
 * @param payloadJson    raw JSON body
 */
public record IncomingWebhook(
        String deliveryId, String eventType, String action, Long installationId, String payloadJson) {

    public static final int MAX_HEADER_LENGTH = 64;

    public IncomingWebhook {
        requireHeader(deliveryId, "X-GitHub-Delivery");
        requireHeader(eventType, "X-GitHub-Event");
        Objects.requireNonNull(payloadJson, "payloadJson");
    }

    private static void requireHeader(String value, String header) {
        if (value == null || value.isBlank() || value.length() > MAX_HEADER_LENGTH) {
            throw new IllegalArgumentException(header + " must be present and at most "
                    + MAX_HEADER_LENGTH + " characters");
        }
    }

    @Override
    public String toString() {
        // Never print the payload: it can be large and may contain private repository data.
        return "IncomingWebhook[deliveryId=%s, eventType=%s, action=%s, installationId=%s]"
                .formatted(deliveryId, eventType, action, installationId);
    }
}
