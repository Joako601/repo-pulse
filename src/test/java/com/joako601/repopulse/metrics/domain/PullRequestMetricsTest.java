package com.joako601.repopulse.metrics.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;

import com.joako601.repopulse.metrics.domain.PullRequestFacts.Review;
import com.joako601.repopulse.shared.DurationSummary;
import com.joako601.repopulse.shared.Period;
import com.joako601.repopulse.shared.PullRequestSize;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class PullRequestMetricsTest {

    private static final Period NOVEMBER = new Period(LocalDate.parse("2026-11-01"), LocalDate.parse("2026-12-01"));

    @Test
    void countsEachEventInThePeriodItHappened() {
        var metrics = PullRequestMetrics.calculate(NOVEMBER, List.of(
                pr("2026-10-20T00:00:00Z").merged("2026-11-01T00:00:00Z").build(), // merged on the first instant
                pr("2026-11-30T23:59:59Z").merged("2026-12-01T00:00:00Z").build(), // opened on the last second
                pr("2026-11-05T00:00:00Z").closed("2026-11-06T00:00:00Z").build(),
                pr("2026-11-07T00:00:00Z").build()));

        assertThat(metrics.opened()).isEqualTo(3);
        assertThat(metrics.merged()).isEqualTo(1);
        assertThat(metrics.closedWithoutMerge()).isEqualTo(1);
        assertThat(metrics.timeToMerge()).isEqualTo(new DurationSummary(1, Duration.ofDays(12), Duration.ofDays(12), Duration.ofDays(12)));
    }

    @Test
    void firstReviewIgnoresTheAuthorAndBots() {
        var metrics = PullRequestMetrics.calculate(NOVEMBER, List.of(pr("2026-11-02T10:00:00Z")
                .review("Octocat", false, "2026-11-02T10:05:00Z")
                .review("lint[bot]", true, "2026-11-02T10:10:00Z")
                .review("hubot", false, "2026-11-02T16:00:00Z")
                .review("mona", false, "2026-11-02T13:00:00Z").build()));

        assertThat(metrics.timeToFirstReview().median()).isEqualTo(Duration.ofHours(3));
    }

    @Test
    void draftsWaitForReviewFromTheMomentTheyAreReady() {
        var reviewedOnceReady = pr("2026-11-02T10:00:00Z").ready("2026-11-04T10:00:00Z")
                .review("hubot", false, "2026-11-04T12:00:00Z").build();
        var reviewedAsDraft = pr("2026-11-02T10:00:00Z").ready("2026-11-04T10:00:00Z")
                .review("hubot", false, "2026-11-02T11:00:00Z").build();

        assertThat(reviewedOnceReady.timeToFirstReview()).contains(Duration.ofHours(2));
        assertThat(reviewedAsDraft.timeToFirstReview()).contains(Duration.ofHours(1));
    }

    @Test
    void mergedWithoutReviewMeansNobodyElseReviewedItBeforeMerging() {
        var metrics = PullRequestMetrics.calculate(NOVEMBER, List.of(
                pr("2026-11-02T10:00:00Z").merged("2026-11-03T10:00:00Z").build(),
                pr("2026-11-02T10:00:00Z").merged("2026-11-03T10:00:00Z").review("lint[bot]", true, "2026-11-02T10:01:00Z").build(),
                pr("2026-11-02T10:00:00Z").merged("2026-11-03T10:00:00Z").review("hubot", false, "2026-11-04T10:00:00Z").build(),
                pr("2026-11-02T10:00:00Z").merged("2026-11-03T10:00:00Z").review("hubot", false, "2026-11-02T12:00:00Z").build()));

        assertThat(metrics.merged()).isEqualTo(4);
        assertThat(metrics.mergedWithoutReview()).isEqualTo(3);
    }

    @Test
    void groupsMergedPullRequestsBySize() {
        var metrics = PullRequestMetrics.calculate(NOVEMBER, List.of(
                pr("2026-11-02T10:00:00Z").merged("2026-11-03T10:00:00Z").size(PullRequestSize.M).build(),
                pr("2026-11-02T10:00:00Z").merged("2026-11-03T10:00:00Z").size(null).build(),
                pr("2026-11-02T10:00:00Z").size(PullRequestSize.XL).build()));

        assertThat(metrics.mergedBySize()).containsExactly(entry(PullRequestSize.XS, 0), entry(PullRequestSize.S, 0),
                entry(PullRequestSize.M, 1), entry(PullRequestSize.L, 0), entry(PullRequestSize.XL, 0));
    }

    @Test
    void emptyPeriodHasNoPercentiles() {
        var metrics = PullRequestMetrics.calculate(NOVEMBER, List.of());

        assertThat(metrics.opened()).isZero();
        assertThat(metrics.timeToMerge()).isEqualTo(new DurationSummary(0, null, null, null));
    }

    private static Builder pr(String openedAt) {
        return new Builder(openedAt);
    }

    private static final class Builder {
        private final Instant openedAt;
        private Instant readyAt;
        private Instant mergedAt;
        private Instant closedAt;
        private PullRequestSize size = PullRequestSize.S;
        private final List<Review> reviews = new ArrayList<>();

        Builder(String openedAt) {
            this.openedAt = Instant.parse(openedAt);
        }

        Builder ready(String at) {
            readyAt = Instant.parse(at);
            return this;
        }

        Builder merged(String at) {
            mergedAt = closedAt = Instant.parse(at);
            return this;
        }

        Builder closed(String at) {
            closedAt = Instant.parse(at);
            return this;
        }

        Builder size(PullRequestSize size) {
            this.size = size;
            return this;
        }

        Builder review(String login, boolean bot, String at) {
            reviews.add(new Review(login, bot, Instant.parse(at)));
            return this;
        }

        PullRequestFacts build() {
            return new PullRequestFacts("octocat", openedAt, readyAt, mergedAt, closedAt, size, List.copyOf(reviews));
        }
    }
}
