package com.joako601.repopulse.health.config;

import com.joako601.repopulse.health.domain.HealthRules;
import com.joako601.repopulse.health.domain.IndicatorType;
import com.joako601.repopulse.health.domain.Threshold;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import java.util.EnumMap;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Limits for repository health ({@code app.health.*}). To change one, set both its {@code warning} and
 * its {@code critical} value.
 *
 * @param minimumSample       cases a median or percentage needs to be rated
 * @param staleAfter          an open pull request without changes for this long is stale
 * @param unansweredAfter     an open issue without a response for this long is unanswered
 * @param timeToMerge         median
 * @param timeToFirstReview   median
 * @param mergedWithoutReview percentage of those merged
 * @param largePullRequests   percentage of L and XL among those merged
 * @param stalePullRequests   how many
 * @param conventionalTitles  percentage of those merged; worse the lower it is
 * @param unreleasedChanges   time since the last version, when there is something to release
 * @param failingPullRequests open ones with failing checks
 * @param timeToFirstResponse of issues, median
 * @param unansweredIssues    how many
 */
@Validated
@ConfigurationProperties("app.health")
public record HealthProperties(
        @Min(1) @DefaultValue("5") int minimumSample,
        @NotNull @DefaultValue("14d") Duration staleAfter,
        @NotNull @DefaultValue("7d") Duration unansweredAfter,
        @Valid TimeLimits timeToMerge,
        @Valid TimeLimits timeToFirstReview,
        @Valid Limits mergedWithoutReview,
        @Valid Limits largePullRequests,
        @Valid Limits stalePullRequests,
        @Valid Limits conventionalTitles,
        @Valid TimeLimits unreleasedChanges,
        @Valid Limits failingPullRequests,
        @Valid TimeLimits timeToFirstResponse,
        @Valid Limits unansweredIssues) {

    public HealthProperties {
        timeToMerge = or(timeToMerge, hours(48, 7 * 24));
        timeToFirstReview = or(timeToFirstReview, hours(24, 3 * 24));
        mergedWithoutReview = or(mergedWithoutReview, new Limits(25.0, 50.0));
        largePullRequests = or(largePullRequests, new Limits(20.0, 40.0));
        stalePullRequests = or(stalePullRequests, new Limits(1.0, 5.0));
        conventionalTitles = or(conventionalTitles, new Limits(80.0, 50.0));
        unreleasedChanges = or(unreleasedChanges, hours(30 * 24, 90 * 24));
        failingPullRequests = or(failingPullRequests, new Limits(1.0, 5.0));
        timeToFirstResponse = or(timeToFirstResponse, hours(48, 7 * 24));
        unansweredIssues = or(unansweredIssues, new Limits(1.0, 5.0));
    }

    public record Limits(@NotNull Double warning, @NotNull Double critical) {
    }

    public record TimeLimits(@NotNull Duration warning, @NotNull Duration critical) {

        private Limits in(Duration unit) {
            return new Limits((double) warning.toSeconds() / unit.toSeconds(), (double) critical.toSeconds() / unit.toSeconds());
        }
    }

    /** @throws IllegalArgumentException if a critical limit is milder than its warning one */
    public HealthRules rules() {
        Duration hour = Duration.ofHours(1);
        Map<IndicatorType, Threshold> thresholds = new EnumMap<>(IndicatorType.class);
        put(thresholds, IndicatorType.TIME_TO_MERGE, timeToMerge.in(hour));
        put(thresholds, IndicatorType.TIME_TO_FIRST_REVIEW, timeToFirstReview.in(hour));
        put(thresholds, IndicatorType.MERGED_WITHOUT_REVIEW, mergedWithoutReview);
        put(thresholds, IndicatorType.LARGE_PULL_REQUESTS, largePullRequests);
        put(thresholds, IndicatorType.STALE_PULL_REQUESTS, stalePullRequests);
        put(thresholds, IndicatorType.CONVENTIONAL_TITLES, conventionalTitles);
        put(thresholds, IndicatorType.UNRELEASED_CHANGES, unreleasedChanges.in(Duration.ofDays(1)));
        put(thresholds, IndicatorType.FAILING_PULL_REQUESTS, failingPullRequests);
        put(thresholds, IndicatorType.TIME_TO_FIRST_RESPONSE, timeToFirstResponse.in(hour));
        put(thresholds, IndicatorType.UNANSWERED_ISSUES, unansweredIssues);
        return new HealthRules(minimumSample, thresholds);
    }

    private static void put(Map<IndicatorType, Threshold> thresholds, IndicatorType type, Limits limits) {
        thresholds.put(type, new Threshold(limits.warning(), limits.critical(), type.direction()));
    }

    private static TimeLimits hours(long warning, long critical) {
        return new TimeLimits(Duration.ofHours(warning), Duration.ofHours(critical));
    }

    private static <T> T or(T value, T defaultValue) {
        return value != null ? value : defaultValue;
    }
}
