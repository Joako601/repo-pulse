package com.joako601.repopulse.ingestion.domain;

/**
 * A stored webhook delivery claimed by the worker for processing.
 *
 * @param attempts failed processing attempts so far
 */
public record InboxEvent(long id, String deliveryId, String eventType, String action, String payloadJson,
        int attempts) {

    @Override
    public String toString() {
        return "InboxEvent[id=%d, deliveryId=%s, eventType=%s, action=%s, attempts=%d]"
                .formatted(id, deliveryId, eventType, action, attempts);
    }
}
