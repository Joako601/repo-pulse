package com.joako601.repopulse.health.domain;

import java.util.Objects;

/**
 * Limits from which a value deserves attention.
 */
public record Threshold(double warning, double critical, Direction direction) {

    public enum Direction {
        /** Worse the higher it is; the limit itself is still fine. */
        ABOVE,
        /** Worse the higher it is, from the limit on. */
        AT_LEAST,
        /** Worse the lower it is; the limit itself is still fine. */
        BELOW
    }

    public Threshold {
        Objects.requireNonNull(direction, "direction");
        if (direction == Direction.BELOW ? critical > warning : critical < warning) {
            throw new IllegalArgumentException("The critical limit (%s) must not be reached before the warning one (%s)"
                    .formatted(critical, warning));
        }
    }

    public HealthStatus rate(double value) {
        if (isBeyond(value, critical)) {
            return HealthStatus.CRITICAL;
        }
        return isBeyond(value, warning) ? HealthStatus.WARNING : HealthStatus.GOOD;
    }

    private boolean isBeyond(double value, double limit) {
        return switch (direction) {
            case ABOVE -> value > limit;
            case AT_LEAST -> value >= limit;
            case BELOW -> value < limit;
        };
    }
}
