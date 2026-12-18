package com.joako601.repopulse.github.adapters.rest;

import java.time.Instant;
import org.springframework.http.HttpHeaders;

/**
 * Rate-limit headers GitHub returns on its API responses.
 */
final class RateLimitHeaders {

    static final String LIMIT = "X-RateLimit-Limit";
    static final String REMAINING = "X-RateLimit-Remaining";
    /** Epoch seconds at which the current window resets. */
    static final String RESET = "X-RateLimit-Reset";
    static final String RESOURCE = "X-RateLimit-Resource";

    private RateLimitHeaders() {
    }

    /** Whether a rejected call was rejected because of a rate limit, primary or secondary. */
    static boolean indicateLimit(HttpHeaders headers) {
        return "0".equals(headers.getFirst(REMAINING)) || headers.containsHeader(HttpHeaders.RETRY_AFTER);
    }

    /** Earliest moment a rate-limited call can be retried. */
    static Instant retryAfter(HttpHeaders headers, Instant now) {
        String retryAfter = headers.getFirst(HttpHeaders.RETRY_AFTER);
        if (retryAfter != null && retryAfter.matches("\\d+")) {
            return now.plusSeconds(Long.parseLong(retryAfter));
        }
        String reset = headers.getFirst(RESET);
        if (reset != null && reset.matches("\\d+")) {
            return Instant.ofEpochSecond(Long.parseLong(reset));
        }
        // GitHub's guidance for secondary limits without headers: wait at least a minute.
        return now.plusSeconds(60);
    }
}
