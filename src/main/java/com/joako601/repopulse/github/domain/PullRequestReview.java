package com.joako601.repopulse.github.domain;

import java.time.Instant;
import java.util.Objects;

/**
 * A submitted review of a pull request.
 *
 * @param reviewerLogin null if the account was deleted
 */
public record PullRequestReview(
        long id, long pullRequestId, String reviewerLogin, boolean reviewerIsBot, ReviewState state, Instant submittedAt) {

    public PullRequestReview {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(submittedAt, "submittedAt");
    }
}
