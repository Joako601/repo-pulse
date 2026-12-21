package com.joako601.repopulse.health.domain;

import java.util.Comparator;
import java.util.List;

/**
 * All the indicators of a repository.
 *
 * @param status the worst among the known ones; unknown if none is
 */
public record HealthReport(HealthStatus status, List<Indicator> indicators) {

    public static HealthReport of(List<Indicator> indicators) {
        List<Indicator> sorted = indicators.stream().sorted(Comparator.comparing(Indicator::type)).toList();
        return new HealthReport(sorted.stream().map(Indicator::status).max(Comparator.naturalOrder())
                .orElse(HealthStatus.UNKNOWN), sorted);
    }
}
