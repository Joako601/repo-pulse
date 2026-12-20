package com.joako601.repopulse.ingestion.events;

import java.time.Instant;
import java.util.List;

/**
 * Pull request as described in a webhook payload. The body is intentionally left out: events are
 * persisted by the event publication registry and the body can be large or sensitive. Consumers
 * that need it fetch the current pull request from GitHub.
 *
 * @param breakingChange whether the title or the body announces one, see {@code ConventionalTitle}
 * @param mergeCommitSha commit the merge left on the base branch; null until merged
 * @param state {@code open} or {@code closed}, as GitHub reports it; see {@link #merged()}
 */
public record PullRequestInfo(
        long id,
        int number,
        String title,
        String authorLogin,
        String state,
        boolean draft,
        boolean merged,
        Integer additions,
        Integer deletions,
        Integer changedFiles,
        String headSha,
        String baseRef,
        List<String> labels,
        Instant createdAt,
        Instant updatedAt,
        Instant mergedAt,
        Instant closedAt,
        boolean breakingChange,
        String mergeCommitSha) {

    public PullRequestInfo {
        labels = labels == null ? List.of() : List.copyOf(labels);
    }
}
