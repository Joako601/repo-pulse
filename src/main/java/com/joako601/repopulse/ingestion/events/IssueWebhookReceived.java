package com.joako601.repopulse.ingestion.events;

/**
 * An {@code issues} webhook was accepted. Published for every action (opened, edited, closed, reopened,
 * deleted, transferred, labeled, ...); consumers filter the actions they care about. GitHub does not send
 * this event for pull requests.
 */
public record IssueWebhookReceived(
        String deliveryId,
        String action,
        long installationId,
        RepositoryInfo repository,
        IssueInfo issue) {
}
