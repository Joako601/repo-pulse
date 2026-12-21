package com.joako601.repopulse.ingestion.events;

import java.time.Instant;

/**
 * An issue as described in a webhook payload, without its title or text, which can be sensitive.
 *
 * @param authorLogin null if the account was deleted
 * @param state       {@code open} or {@code closed}
 * @param stateReason why it was closed ({@code completed}, {@code not_planned}, ...); null if unknown
 */
public record IssueInfo(
        long id,
        int number,
        String authorLogin,
        boolean authorIsBot,
        String state,
        String stateReason,
        Instant createdAt,
        Instant updatedAt,
        Instant closedAt) {
}
