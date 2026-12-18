package com.joako601.repopulse.github;

import java.time.Instant;
import java.util.List;

/**
 * A pull request as currently returned by the GitHub API.
 *
 * @param state {@code open} or {@code closed}
 */
public record PullRequestSnapshot(
        long id,
        int number,
        String title,
        String body,
        String state,
        boolean draft,
        int additions,
        int deletions,
        List<String> labels,
        Instant updatedAt) {

    public PullRequestSnapshot {
        body = body == null ? "" : body;
        labels = labels == null ? List.of() : List.copyOf(labels);
    }

    public int changedLines() {
        return additions + deletions;
    }

    @Override
    public String toString() {
        return "PullRequestSnapshot[id=%d, number=%d, state=%s, additions=%d, deletions=%d, labels=%s]"
                .formatted(id, number, state, additions, deletions, labels);
    }
}
