package com.joako601.repopulse.shared;

import java.time.Duration;
import java.util.Objects;

/**
 * Delay before retrying something that failed: {@code base * 2^(failures-1)}, capped at {@code max}.
 */
public record ExponentialBackoff(Duration base, Duration max) {

    public ExponentialBackoff {
        Objects.requireNonNull(base, "base");
        Objects.requireNonNull(max, "max");
        if (base.isNegative() || base.isZero() || max.compareTo(base) < 0) {
            throw new IllegalArgumentException("Require 0 < base <= max");
        }
    }

    /** @param failures consecutive failures so far (≥ 1) */
    public Duration delayAfter(int failures) {
        if (failures < 1) {
            throw new IllegalArgumentException("failures must be at least 1");
        }
        // Cap the exponent first so the shift cannot overflow after many failures.
        Duration delay = base.multipliedBy(1L << Math.min(failures - 1, 30));
        return delay.compareTo(max) > 0 ? max : delay;
    }
}
