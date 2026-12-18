package com.joako601.repopulse.metrics.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class DurationSummaryTest {

    @Test
    void medianOfOddCountIsTheMiddleValue() {
        assertThat(hours(9, 1, 5).median()).isEqualTo(Duration.ofHours(5));
    }

    @Test
    void medianOfEvenCountIsTheMidpoint() {
        assertThat(hours(1, 2, 4, 100).median()).isEqualTo(Duration.ofHours(3));
    }

    @Test
    void interpolatesPercentiles() {
        // 0..10 hours: the p-th percentile is exactly p/10 hours.
        var summary = DurationSummary.of(IntStream.rangeClosed(0, 10).mapToObj(Duration::ofHours).toList());

        assertThat(summary).isEqualTo(new DurationSummary(11, Duration.ofHours(5), Duration.ofMinutes(450), Duration.ofHours(9)));
    }

    @Test
    void singleValueIsEveryPercentile() {
        assertThat(hours(7)).isEqualTo(new DurationSummary(1, Duration.ofHours(7), Duration.ofHours(7), Duration.ofHours(7)));
    }

    private static DurationSummary hours(Integer... hours) {
        return DurationSummary.of(List.of(hours).stream().map(Duration::ofHours).toList());
    }
}
