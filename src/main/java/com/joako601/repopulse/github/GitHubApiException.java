package com.joako601.repopulse.github;

/**
 * A GitHub API call failed. Callers running inside event listeners should let it propagate so the
 * event publication stays incomplete and is retried later.
 */
public class GitHubApiException extends RuntimeException {

    private final int statusCode;

    public GitHubApiException(int statusCode, String message) {
        super(message);
        this.statusCode = statusCode;
    }

    public GitHubApiException(int statusCode, String message, Throwable cause) {
        super(message, cause);
        this.statusCode = statusCode;
    }

    /** HTTP status returned by GitHub, or 0 if no response was received. */
    public int statusCode() {
        return statusCode;
    }
}
