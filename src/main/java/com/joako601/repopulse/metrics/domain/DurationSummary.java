package com.joako601.repopulse.metrics.domain;

import java.time.Duration;
import java.util.Collection;
import java.util.List;

/**
 * Distribution of a set of durations. Percentiles instead of an average, which a few pull requests
 * left open for months would distort.
 *
 * @param count  how many durations were measured; with 0 the percentiles are null
 */
public record DurationSummary(int count, Duration median, Duration p75, Duration p90) {

    public static DurationSummary of(Collection<Duration> durations) {
        if (durations.isEmpty()) {
            return new DurationSummary(0, null, null, null);
        }
        List<Duration> sorted = durations.stream().sorted().toList();
        return new DurationSummary(sorted.size(), percentile(sorted, 0.5), percentile(sorted, 0.75), percentile(sorted, 0.9));
    }

    /** Interpolates between the two closest values, so the median of an even count is their midpoint. */
    private static Duration percentile(List<Duration> sorted, double fraction) {
        double position = fraction * (sorted.size() - 1);
        int index = (int) position;
        Duration lower = sorted.get(index);
        if (index + 1 == sorted.size()) {
            return lower;
        }
        long gap = sorted.get(index + 1).minus(lower).toMillis();
        return lower.plusMillis(Math.round(gap * (position - index)));
    }
}
