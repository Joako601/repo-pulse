package com.joako601.repopulse.ingestion.domain;

import com.joako601.repopulse.shared.ExponentialBackoff;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * Exponential backoff for failed inbox events: {@code baseDelay * 2^(attempt-1)}, capped at
 * {@code maxDelay}, for at most {@code maxAttempts} attempts.
 */
public record RetryPolicy(int maxAttempts, Duration baseDelay, Duration maxDelay) {

    public RetryPolicy {
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("maxAttempts must be at least 1");
        }
        new ExponentialBackoff(baseDelay, maxDelay); // validates both
    }

    /**
     * @param failedAttempts attempts that have failed, including the one that just failed (≥ 1)
     * @return when to try again, or empty if the event has used up its attempts
     */
    public Optional<Instant> nextAttemptAt(int failedAttempts, Instant now) {
        if (failedAttempts < 1) {
            throw new IllegalArgumentException("failedAttempts must be at least 1");
        }
        if (failedAttempts >= maxAttempts) {
            return Optional.empty();
        }
        return Optional.of(now.plus(new ExponentialBackoff(baseDelay, maxDelay).delayAfter(failedAttempts)));
    }
}
