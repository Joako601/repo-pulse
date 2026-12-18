package com.joako601.repopulse.github.application;

import com.joako601.repopulse.github.domain.PullRequest;
import com.joako601.repopulse.github.domain.PullRequestReview;
import com.joako601.repopulse.shared.RepositoryRef;
import java.time.Instant;
import java.util.List;

/**
 * Port to read a repository's past pull requests from GitHub, most recently updated first.
 */
public interface PullRequestHistory {

    /**
     * @param cursor {@link Page#nextCursor()} of the previous page, or null for the first one
     * @throws com.joako601.repopulse.github.GitHubApiException if GitHub cannot answer
     */
    Page fetch(RepositoryRef repository, long repositoryId, String cursor, int pageSize);

    /** @param nextCursor null on the last page */
    record Page(List<Entry> entries, String nextCursor) {
    }

    /** @param readyForReviewAt when it first stopped being a draft; null if it never was one */
    record Entry(PullRequest pullRequest, Instant readyForReviewAt, List<PullRequestReview> reviews) {
    }
}
