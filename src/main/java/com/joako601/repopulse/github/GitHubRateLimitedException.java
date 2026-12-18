package com.joako601.repopulse.github;

import java.time.Instant;

/**
 * GitHub rejected a call because a primary or secondary rate limit was exhausted.
 */
public class GitHubRateLimitedException extends GitHubApiException {

    private final Instant retryAfter;

    public GitHubRateLimitedException(int statusCode, Instant retryAfter) {
        super(statusCode, "GitHub rate limit exceeded; retry after " + retryAfter);
        this.retryAfter = retryAfter;
    }

    /** Earliest moment a retry can succeed. */
    public Instant retryAfter() {
        return retryAfter;
    }
}
