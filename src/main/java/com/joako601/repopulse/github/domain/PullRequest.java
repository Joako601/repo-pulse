package com.joako601.repopulse.github.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * Basic pull request data kept for metrics and changelogs (phase 2).
 *
 * @param gitHubUpdatedAt GitHub's {@code updated_at}; used to discard out-of-order events
 */
public record PullRequest(
        long id,
        long repositoryId,
        int number,
        String title,
        String authorLogin,
        PullRequestState state,
        boolean draft,
        Integer additions,
        Integer deletions,
        Integer changedFiles,
        String headSha,
        String baseRef,
        Instant openedAt,
        Instant mergedAt,
        Instant closedAt,
        Instant gitHubUpdatedAt) {

    public PullRequest {
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(openedAt, "openedAt");
        Objects.requireNonNull(gitHubUpdatedAt, "gitHubUpdatedAt");
    }

    /** Time from opening to merge, if merged. First metric phase 2 builds on. */
    public Optional<Duration> timeToMerge() {
        return mergedAt == null ? Optional.empty() : Optional.of(Duration.between(openedAt, mergedAt));
    }
}
