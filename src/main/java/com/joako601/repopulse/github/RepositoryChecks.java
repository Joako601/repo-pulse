package com.joako601.repopulse.github;

import com.joako601.repopulse.shared.RepositoryRef;
import java.util.List;

/**
 * Public port to read the current state of CI from GitHub. It requires the App's "Checks" and "Commit
 * statuses" permissions, and combines both: checks come from GitHub Actions and other Apps, statuses from
 * older integrations.
 */
public interface RepositoryChecks {

    /**
     * @throws GitHubApiException with status 403 if the App lacks a permission
     * @throws GitHubRateLimitedException if the quota is exhausted
     */
    Checks current(RepositoryRef repository);

    /**
     * @param defaultBranch    state of its last commit
     * @param openPullRequests the most recently updated ones, up to 100
     * @param openCount        all of them
     */
    record Checks(CheckState defaultBranch, List<PullRequestChecks> openPullRequests, int openCount) {
    }

    record PullRequestChecks(int number, CheckState state) {
    }

    enum CheckState {
        SUCCESS,
        PENDING,
        FAILURE,
        /** The commit has neither checks nor statuses. */
        NONE
    }
}
