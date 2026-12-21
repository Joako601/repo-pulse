package com.joako601.repopulse.health.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class HealthReportTest {

    @ParameterizedTest
    @CsvSource({
            "GOOD,    GOOD,     GOOD",
            "GOOD,    UNKNOWN,  GOOD",
            "WARNING, GOOD,     WARNING",
            "WARNING, UNKNOWN,  WARNING",
            "WARNING, CRITICAL, CRITICAL",
            "UNKNOWN, UNKNOWN,  UNKNOWN" })
    void statusIsTheWorstOfTheKnownOnes(HealthStatus first, HealthStatus second, HealthStatus expected) {
        assertThat(report(first, second).status()).isEqualTo(expected);
        assertThat(report(second, first).status()).isEqualTo(expected);
    }

    @Test
    void reportsIndicatorsInAFixedOrder() {
        var report = HealthReport.of(List.of(
                indicator(IndicatorType.HISTORY_IMPORT, HealthStatus.GOOD),
                indicator(IndicatorType.UNRELEASED_CHANGES, HealthStatus.CRITICAL),
                indicator(IndicatorType.TIME_TO_MERGE, HealthStatus.UNKNOWN)));

        assertThat(report.indicators()).extracting(Indicator::type).containsExactly(
                IndicatorType.TIME_TO_MERGE, IndicatorType.UNRELEASED_CHANGES, IndicatorType.HISTORY_IMPORT);
    }

    private static HealthReport report(HealthStatus first, HealthStatus second) {
        return HealthReport.of(List.of(indicator(IndicatorType.TIME_TO_MERGE, first),
                indicator(IndicatorType.HISTORY_IMPORT, second)));
    }

    private static Indicator indicator(IndicatorType type, HealthStatus status) {
        return new Indicator(type, status, null, null, null);
    }
}
