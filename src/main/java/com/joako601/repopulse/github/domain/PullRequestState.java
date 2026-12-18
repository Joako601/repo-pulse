package com.joako601.repopulse.github.domain;

/**
 * Lifecycle state of a pull request. GitHub reports only {@code open}/{@code closed}; a closed pull
 * request that was merged is {@link #MERGED} here, which is what metrics and changelogs care about.
 */
public enum PullRequestState {
    OPEN,
    CLOSED,
    MERGED;

    public static PullRequestState of(String gitHubState, boolean merged) {
        if (merged) {
            return MERGED;
        }
        return "open".equalsIgnoreCase(gitHubState) ? OPEN : CLOSED;
    }
}
