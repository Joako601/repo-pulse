package com.joako601.repopulse.github.application;

import com.joako601.repopulse.github.domain.Issue;
import com.joako601.repopulse.shared.RepositoryRef;
import java.util.List;

/**
 * Port to read a repository's past issues from GitHub, most recently updated first. Pull requests are
 * not included.
 */
public interface IssueHistory {

    /**
     * @param cursor {@link Page#nextCursor()} of the previous page, or null for the first one
     * @throws com.joako601.repopulse.github.GitHubApiException if GitHub cannot answer
     */
    Page fetch(RepositoryRef repository, long repositoryId, String cursor, int pageSize);

    /** @param nextCursor null on the last page */
    record Page(List<Issue> issues, String nextCursor) {
    }
}
