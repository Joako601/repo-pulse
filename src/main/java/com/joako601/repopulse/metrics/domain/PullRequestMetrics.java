package com.joako601.repopulse.metrics.domain;

import com.joako601.repopulse.shared.DurationSummary;
import com.joako601.repopulse.shared.Period;
import com.joako601.repopulse.shared.PullRequestSize;
import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Metrics of one period.
 *
 * @param opened              pull requests opened in the period
 * @param merged              merged in the period, whenever they were opened
 * @param closedWithoutMerge  closed in the period without merging
 * @param mergedWithoutReview those merged that nobody but the author or a bot had reviewed
 * @param timeToMerge         from opening to merging, of those merged in the period
 * @param timeToFirstReview   of those opened in the period that already have a review
 * @param mergedBySize        those merged by size, with every size present; unknown sizes are left out
 */
public record PullRequestMetrics(Period period, int opened, int merged, int closedWithoutMerge,
        int mergedWithoutReview, DurationSummary timeToMerge, DurationSummary timeToFirstReview,
        Map<PullRequestSize, Integer> mergedBySize) {

    public static PullRequestMetrics calculate(Period period, Collection<PullRequestFacts> pullRequests) {
        List<PullRequestFacts> opened = pullRequests.stream().filter(pr -> period.contains(pr.openedAt())).toList();
        List<PullRequestFacts> merged = pullRequests.stream().filter(pr -> period.contains(pr.mergedAt())).toList();
        long closedWithoutMerge = pullRequests.stream()
                .filter(pr -> !pr.isMerged() && period.contains(pr.closedAt()))
                .count();

        Map<PullRequestSize, Integer> bySize = new EnumMap<>(PullRequestSize.class);
        for (PullRequestSize size : PullRequestSize.values()) {
            bySize.put(size, (int) merged.stream().filter(pr -> pr.size() == size).count());
        }
        return new PullRequestMetrics(period, opened.size(), merged.size(), (int) closedWithoutMerge,
                (int) merged.stream().filter(PullRequestFacts::isMergedWithoutReview).count(),
                DurationSummary.of(merged.stream().map(PullRequestFacts::timeToMerge).toList()),
                DurationSummary.of(opened.stream().flatMap(pr -> pr.timeToFirstReview().stream()).toList()),
                bySize);
    }
}
