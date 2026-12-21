package com.joako601.repopulse.metrics;

import com.joako601.repopulse.shared.DurationSummary;
import com.joako601.repopulse.shared.Period;
import com.joako601.repopulse.shared.PullRequestSize;
import java.util.Map;

/**
 * Public port for other modules: how pull requests move through a repository, from the stored data.
 */
public interface PullRequestFlow {

    Flow of(long repositoryId, Period period);

    /**
     * @param merged              merged in the period
     * @param mergedWithoutReview those that nobody but the author or a bot had reviewed
     * @param timeToMerge         of those merged in the period
     * @param timeToFirstReview   of those opened in the period that already have a review
     * @param mergedBySize        those merged, leaving out unknown sizes
     */
    record Flow(int merged, int mergedWithoutReview, DurationSummary timeToMerge, DurationSummary timeToFirstReview,
            Map<PullRequestSize, Integer> mergedBySize) {
    }
}
