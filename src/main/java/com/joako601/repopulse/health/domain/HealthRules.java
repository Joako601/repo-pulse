package com.joako601.repopulse.health.domain;

import java.time.Duration;
import java.util.EnumMap;
import java.util.Map;

/**
 * Rates measurements with the configured limits.
 *
 * @param minimumSample medians and percentages of fewer cases are unknown: one or two pull requests say
 *                      nothing about a repository
 * @param thresholds    one for each type that has a direction
 */
public record HealthRules(int minimumSample, Map<IndicatorType, Threshold> thresholds) {

    public HealthRules {
        thresholds = new EnumMap<>(thresholds);
        for (IndicatorType type : IndicatorType.values()) {
            Threshold threshold = thresholds.get(type);
            if (type.direction() != (threshold == null ? null : threshold.direction())) {
                throw new IllegalArgumentException("Wrong or missing threshold for " + type);
            }
        }
    }

    /** @param median null when nothing was measured */
    public Indicator median(IndicatorType type, int count, Duration median) {
        return count < minimumSample ? notEnough(type, count) : number(type, median.toSeconds() / 3600.0, null);
    }

    public Indicator percentage(IndicatorType type, int part, int total) {
        return total < minimumSample ? notEnough(type, total)
                : number(type, 100.0 * part / total, "%d of %d".formatted(part, total));
    }

    public Indicator count(IndicatorType type, int count, String detail) {
        return number(type, count, detail);
    }

    public Indicator days(IndicatorType type, Duration elapsed, String detail) {
        return number(type, elapsed.toSeconds() / 86400.0, detail);
    }

    /** For indicators whose status does not come from comparing a number. */
    public Indicator fixed(IndicatorType type, HealthStatus status, Double value, String detail) {
        return new Indicator(type, status, value, thresholds.get(type), detail);
    }

    public Indicator unknown(IndicatorType type, String reason) {
        return fixed(type, HealthStatus.UNKNOWN, null, reason);
    }

    private Indicator number(IndicatorType type, double value, String detail) {
        Threshold threshold = thresholds.get(type);
        return new Indicator(type, threshold.rate(value), value, threshold, detail);
    }

    private Indicator notEnough(IndicatorType type, int count) {
        return unknown(type, "Not enough data: %d of at least %d".formatted(count, minimumSample));
    }
}
