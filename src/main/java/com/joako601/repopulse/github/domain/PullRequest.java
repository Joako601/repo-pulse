package com.joako601.repopulse.github.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * Basic pull request data kept for metrics and changelogs.
 *
 * @param gitHubUpdatedAt GitHub's {@code updated_at}; used to discard out-of-order events
 * @param mergeCommitSha  commit the merge left on the base branch; null until merged
 * @param breakingChange  whether its title or body announces one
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
        Instant gitHubUpdatedAt,
        String mergeCommitSha,
        boolean breakingChange) {

    public PullRequest {
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(openedAt, "openedAt");
        Objects.requireNonNull(gitHubUpdatedAt, "gitHubUpdatedAt");
    }

    /** Time from opening to merge, if merged. */
    public Optional<Duration> timeToMerge() {
        return mergedAt == null ? Optional.empty() : Optional.of(Duration.between(openedAt, mergedAt));
    }
}
