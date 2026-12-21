package com.joako601.repopulse.ingestion.events;

import java.time.Instant;

/**
 * An {@code issue_comment} webhook about an issue was accepted. GitHub sends the same event for comments
 * on pull requests; those are ignored and not published.
 */
public record IssueCommentWebhookReceived(
        String deliveryId,
        String action,
        long installationId,
        RepositoryInfo repository,
        IssueInfo issue,
        Comment comment) {

    /**
     * The comment, without its text.
     *
     * @param authorLogin null if the account was deleted
     */
    public record Comment(long id, String authorLogin, boolean authorIsBot, Instant createdAt) {
    }
}
