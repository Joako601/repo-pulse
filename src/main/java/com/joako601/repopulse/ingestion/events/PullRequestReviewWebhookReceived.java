package com.joako601.repopulse.ingestion.events;

import java.time.Instant;

/**
 * A {@code pull_request_review} webhook was accepted: a review was submitted, edited or dismissed.
 *
 * @param pullRequest the reviewed pull request. GitHub leaves its line and file counts out of this
 *                    webhook, so {@code additions}, {@code deletions} and {@code changedFiles} are null
 */
public record PullRequestReviewWebhookReceived(
        String deliveryId,
        String action,
        long installationId,
        RepositoryInfo repository,
        PullRequestInfo pullRequest,
        Review review) {

    /**
     * The review, without its text, which can be sensitive.
     *
     * @param reviewerLogin null if the account was deleted
     * @param state         as GitHub reports it: {@code approved}, {@code changes_requested},
     *                      {@code commented} or {@code dismissed}
     */
    public record Review(long id, String reviewerLogin, boolean reviewerIsBot, String state, Instant submittedAt) {
    }
}
