package com.joako601.repopulse.ingestion.domain;

/**
 * Lifecycle of a row in the webhook inbox.
 */
public enum InboxStatus {
    /** Stored, not yet processed. */
    PENDING,
    /** Translated and published as a domain event. */
    PROCESSED,
    /** Processing threw; retried with backoff until the attempt limit is reached. */
    FAILED,
    /** Event type we do not handle (e.g. {@code ping}); kept for auditing only. */
    IGNORED
}
