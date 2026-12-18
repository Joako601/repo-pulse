package com.joako601.repopulse.metrics.adapters.web;

import com.joako601.repopulse.github.PullRequestCatalog.CatalogRepository;
import com.joako601.repopulse.github.PullRequestCatalog.ImportStatus;
import com.joako601.repopulse.metrics.application.PullRequestMetricsService.Summary;
import com.joako601.repopulse.metrics.application.PullRequestMetricsService.Trend;
import com.joako601.repopulse.metrics.domain.DurationSummary;
import com.joako601.repopulse.metrics.domain.Interval;
import com.joako601.repopulse.metrics.domain.Period;
import com.joako601.repopulse.metrics.domain.PullRequestMetrics;
import com.joako601.repopulse.shared.PullRequestSize;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * JSON representations of the metrics API.
 */
final class MetricsResponses {

    private MetricsResponses() {
    }

    @Schema(name = "Repository")
    record RepositoryResponse(
            String fullName,
            @JsonProperty("private") boolean isPrivate,
            ImportStatus importStatus,
            @Schema(description = "Moment from which history is imported") Instant dataSince,
            @Schema(description = "End of the last complete import") Instant lastSyncedAt) {

        static RepositoryResponse of(CatalogRepository repository) {
            return new RepositoryResponse(repository.owner() + "/" + repository.name(), repository.isPrivate(),
                    repository.importStatus(), repository.dataSince(), repository.lastSyncedAt());
        }
    }

    @Schema(name = "PullRequestSummary")
    record SummaryResponse(
            String repository,
            LocalDate from,
            @Schema(description = "Exclusive") LocalDate to,
            @Schema(description = "Whether the stored history covers the whole period") boolean historyComplete,
            Instant dataSince,
            @Schema(description = "Pull requests open right now, whatever the period") int openNow,
            MetricsResponse metrics) {

        static SummaryResponse of(Summary summary) {
            Period period = summary.metrics().period();
            return new SummaryResponse(summary.repository(), period.from(), period.to(), summary.coverage().complete(),
                    summary.coverage().dataSince(), summary.openNow(), MetricsResponse.of(summary.metrics()));
        }
    }

    @Schema(name = "PullRequestTrend")
    record TrendResponse(
            String repository,
            LocalDate from,
            @Schema(description = "Exclusive") LocalDate to,
            Interval interval,
            @Schema(description = "Whether the stored history covers the whole period") boolean historyComplete,
            Instant dataSince,
            List<TrendPart> parts) {

        static TrendResponse of(Trend trend, Period period, Interval interval) {
            return new TrendResponse(trend.repository(), period.from(), period.to(), interval,
                    trend.coverage().complete(), trend.coverage().dataSince(),
                    trend.parts().stream().map(TrendPart::of).toList());
        }
    }

    record TrendPart(LocalDate from, @Schema(description = "Exclusive") LocalDate to, MetricsResponse metrics) {

        static TrendPart of(PullRequestMetrics metrics) {
            return new TrendPart(metrics.period().from(), metrics.period().to(), MetricsResponse.of(metrics));
        }
    }

    @Schema(name = "PullRequestMetrics")
    record MetricsResponse(
            int opened,
            @Schema(description = "Merged in the period, whenever they were opened") int merged,
            int closedWithoutMerge,
            @Schema(description = "Merged before anyone but the author or a bot reviewed them") int mergedWithoutReview,
            @Schema(description = "From opening to merging, of those merged in the period") DurationResponse timeToMerge,
            @Schema(description = "Until someone other than the author or a bot reviews, of those opened in the "
                    + "period that have a review. Drafts count from the moment they are ready") DurationResponse timeToFirstReview,
            @Schema(description = "Merged pull requests by changed lines") Map<PullRequestSize, Integer> mergedBySize) {

        static MetricsResponse of(PullRequestMetrics metrics) {
            return new MetricsResponse(metrics.opened(), metrics.merged(), metrics.closedWithoutMerge(),
                    metrics.mergedWithoutReview(), DurationResponse.of(metrics.timeToMerge()),
                    DurationResponse.of(metrics.timeToFirstReview()), metrics.mergedBySize());
        }
    }

    @Schema(name = "Durations", description = "Percentiles in hours; null when no pull request was measured")
    record DurationResponse(int pullRequests, Double medianHours, Double p75Hours, Double p90Hours) {

        static DurationResponse of(DurationSummary summary) {
            return new DurationResponse(summary.count(), hours(summary.median()), hours(summary.p75()), hours(summary.p90()));
        }

        private static Double hours(Duration duration) {
            return duration == null ? null : Math.round(duration.toSeconds() / 36.0) / 100.0;
        }
    }
}
