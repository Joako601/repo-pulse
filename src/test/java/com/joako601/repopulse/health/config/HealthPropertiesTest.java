package com.joako601.repopulse.health.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;

import com.joako601.repopulse.health.domain.HealthRules;
import com.joako601.repopulse.health.domain.HealthStatus;
import com.joako601.repopulse.health.domain.Indicator;
import com.joako601.repopulse.health.domain.IndicatorType;
import com.joako601.repopulse.health.domain.Threshold;
import com.joako601.repopulse.health.domain.Threshold.Direction;
import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.SystemEnvironmentPropertySource;

class HealthPropertiesTest {

    private final ApplicationContextRunner context = new ApplicationContextRunner().withUserConfiguration(Config.class);

    @Test
    void defaultsAreTheDocumentedOnes() {
        context.run(started -> {
            assertThat(started.getBean(HealthRules.class).thresholds()).containsOnly(
                    entry(IndicatorType.TIME_TO_MERGE, new Threshold(48, 7 * 24, Direction.ABOVE)),
                    entry(IndicatorType.TIME_TO_FIRST_REVIEW, new Threshold(24, 3 * 24, Direction.ABOVE)),
                    entry(IndicatorType.MERGED_WITHOUT_REVIEW, new Threshold(25, 50, Direction.ABOVE)),
                    entry(IndicatorType.LARGE_PULL_REQUESTS, new Threshold(20, 40, Direction.ABOVE)),
                    entry(IndicatorType.STALE_PULL_REQUESTS, new Threshold(1, 5, Direction.AT_LEAST)),
                    entry(IndicatorType.CONVENTIONAL_TITLES, new Threshold(80, 50, Direction.BELOW)),
                    entry(IndicatorType.UNRELEASED_CHANGES, new Threshold(30, 90, Direction.ABOVE)),
                    entry(IndicatorType.FAILING_PULL_REQUESTS, new Threshold(1, 5, Direction.AT_LEAST)),
                    entry(IndicatorType.TIME_TO_FIRST_RESPONSE, new Threshold(48, 7 * 24, Direction.ABOVE)),
                    entry(IndicatorType.UNANSWERED_ISSUES, new Threshold(1, 5, Direction.AT_LEAST)));
            var properties = started.getBean(HealthProperties.class);
            assertThat(properties.staleAfter()).isEqualTo(Duration.ofDays(14));
            assertThat(properties.unansweredAfter()).isEqualTo(Duration.ofDays(7));
            assertThat(properties.minimumSample()).isEqualTo(5);
        });
    }

    @ParameterizedTest
    @CsvSource({
            "time-to-merge,          TIME_TO_MERGE,          12h, 36h, 12,  36",
            "time-to-first-review,   TIME_TO_FIRST_REVIEW,   90m, 2d,  1.5, 48",
            "merged-without-review,  MERGED_WITHOUT_REVIEW,  5,   10,  5,   10",
            "large-pull-requests,    LARGE_PULL_REQUESTS,    5,   10,  5,   10",
            "stale-pull-requests,    STALE_PULL_REQUESTS,    3,   9,   3,   9",
            "conventional-titles,    CONVENTIONAL_TITLES,    95,  90,  95,  90",
            "unreleased-changes,     UNRELEASED_CHANGES,     36h, 7d,  1.5, 7",
            "failing-pull-requests,  FAILING_PULL_REQUESTS,  3,   9,   3,   9",
            "time-to-first-response, TIME_TO_FIRST_RESPONSE, 1h,  1d,  1,   24",
            "unanswered-issues,      UNANSWERED_ISSUES,      3,   9,   3,   9" })
    void everyLimitCanBeChanged(String property, IndicatorType type, String warning, String critical,
            double expectedWarning, double expectedCritical) {
        context.withPropertyValues(limit(property, "warning", warning), limit(property, "critical", critical))
                .run(started -> assertThat(started.getBean(HealthRules.class).thresholds().get(type))
                        .isEqualTo(new Threshold(expectedWarning, expectedCritical, type.direction())));
    }

    @Test
    void limitsCanBeChangedWithTheEnvironmentVariablesOfTheReadme() {
        context.withInitializer(started -> started.getEnvironment().getPropertySources().addFirst(
                        new SystemEnvironmentPropertySource("test-systemEnvironment", Map.of(
                                "APP_HEALTH_TIMETOMERGE_WARNING", "24h", "APP_HEALTH_TIMETOMERGE_CRITICAL", "72h"))))
                .run(started -> assertThat(started.getBean(HealthRules.class).thresholds())
                        .containsEntry(IndicatorType.TIME_TO_MERGE, new Threshold(24, 72, Direction.ABOVE)));
    }

    @ParameterizedTest
    @ValueSource(strings = { "time-to-merge.warning=1h", "time-to-merge.critical=100d", "stale-pull-requests.warning=1",
            "conventional-titles.critical=10" })
    void refusesToStartWithOnlyOneOfTheTwoValues(String property) {
        context.withPropertyValues("app.health." + property).run(started -> assertThat(started).hasFailed());
    }

    @ParameterizedTest
    @CsvSource({ "time-to-merge,72h,24h", "stale-pull-requests,5,1", "conventional-titles,50,80" })
    void refusesToStartWithContradictoryLimits(String property, String warning, String critical) {
        context.withPropertyValues(limit(property, "warning", warning), limit(property, "critical", critical))
                .run(started -> assertThat(started).hasFailed().getFailure()
                        .hasStackTraceContaining("must not be reached before the warning one"));
    }

    @Test
    void refusesToStartWithoutAMinimumSample() {
        context.withPropertyValues("app.health.minimum-sample=0").run(started -> assertThat(started).hasFailed());
    }

    @Test
    void mediansAndPercentagesNeedTheMinimumSample() {
        context.run(started -> {
            var rules = started.getBean(HealthRules.class);

            assertThat(rules.median(IndicatorType.TIME_TO_MERGE, 0, null)).satisfies(HealthPropertiesTest::isUnknown);
            assertThat(rules.median(IndicatorType.TIME_TO_MERGE, 4, Duration.ofDays(30)))
                    .satisfies(HealthPropertiesTest::isUnknown)
                    .extracting(Indicator::detail).isEqualTo("Not enough data: 4 of at least 5");
            assertThat(rules.percentage(IndicatorType.MERGED_WITHOUT_REVIEW, 4, 4)).satisfies(HealthPropertiesTest::isUnknown);

            assertThat(rules.median(IndicatorType.TIME_TO_MERGE, 5, Duration.ofDays(30)).status()).isEqualTo(HealthStatus.CRITICAL);
            assertThat(rules.percentage(IndicatorType.MERGED_WITHOUT_REVIEW, 5, 5).status()).isEqualTo(HealthStatus.CRITICAL);
        });
        context.withPropertyValues("app.health.minimum-sample=2").run(started -> assertThat(started.getBean(HealthRules.class)
                .percentage(IndicatorType.MERGED_WITHOUT_REVIEW, 0, 2).status()).isEqualTo(HealthStatus.GOOD));
    }

    private static void isUnknown(Indicator indicator) {
        assertThat(indicator.status()).isEqualTo(HealthStatus.UNKNOWN);
        assertThat(indicator.value()).isNull();
        assertThat(indicator.detail()).startsWith("Not enough data");
    }

    private static String limit(String property, String level, String value) {
        return "app.health." + property + "." + level + "=" + value;
    }

    @EnableConfigurationProperties(HealthProperties.class)
    @Import(HealthConfiguration.class)
    static class Config {
    }
}
