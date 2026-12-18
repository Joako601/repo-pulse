package com.joako601.repopulse.github.adapters.rest;

/**
 * Rate-limit headers GitHub returns on every REST response.
 */
final class RateLimitHeaders {

    static final String LIMIT = "X-RateLimit-Limit";
    static final String REMAINING = "X-RateLimit-Remaining";
    /** Epoch seconds at which the current window resets. */
    static final String RESET = "X-RateLimit-Reset";
    static final String RESOURCE = "X-RateLimit-Resource";

    private RateLimitHeaders() {
    }
}
