package com.joako601.repopulse.metrics.domain;

import com.joako601.repopulse.shared.PullRequestSize;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * What metrics need to know about a pull request.
 *
 * @param authorLogin      null if the account was deleted
 * @param readyForReviewAt when it first stopped being a draft; null if it never was one
 * @param size             null if unknown
 */
public record PullRequestFacts(String authorLogin, Instant openedAt, Instant readyForReviewAt, Instant mergedAt,
        Instant closedAt, PullRequestSize size, List<Review> reviews) {

    /** @param reviewerLogin null if the account was deleted */
    public record Review(String reviewerLogin, boolean byBot, Instant submittedAt) {
    }

    public boolean isMerged() {
        return mergedAt != null;
    }

    public Duration timeToMerge() {
        return Duration.between(openedAt, mergedAt);
    }

    /**
     * Time someone waited for the first review; empty if there is none yet. A draft starts waiting when
     * it is marked ready, unless it was reviewed while still a draft.
     */
    public Optional<Duration> timeToFirstReview() {
        return firstReviewAt().map(reviewedAt -> {
            boolean reviewedOnceReady = readyForReviewAt != null && !reviewedAt.isBefore(readyForReviewAt);
            return Duration.between(reviewedOnceReady ? readyForReviewAt : openedAt, reviewedAt);
        });
    }

    public boolean isMergedWithoutReview() {
        return isMerged() && firstReviewAt().filter(reviewedAt -> !reviewedAt.isAfter(mergedAt)).isEmpty();
    }

    private Optional<Instant> firstReviewAt() {
        return reviews.stream().filter(this::isByAnotherPerson).map(Review::submittedAt).min(Instant::compareTo);
    }

    /** Authors answering comments on their own pull request show up as reviewers too. */
    private boolean isByAnotherPerson(Review review) {
        return !review.byBot() && (review.reviewerLogin() == null || !review.reviewerLogin().equalsIgnoreCase(authorLogin));
    }
}
