package com.joako601.repopulse.metrics.adapters.web;

import com.joako601.repopulse.metrics.adapters.web.MetricsResponses.RepositoryResponse;
import com.joako601.repopulse.metrics.adapters.web.MetricsResponses.SummaryResponse;
import com.joako601.repopulse.metrics.adapters.web.MetricsResponses.TrendResponse;
import com.joako601.repopulse.metrics.application.PullRequestMetricsService;
import com.joako601.repopulse.metrics.domain.Interval;
import com.joako601.repopulse.shared.Period;
import com.joako601.repopulse.shared.RequestedPeriod;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.format.annotation.DateTimeFormat.ISO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read API for repositories and their pull request metrics. Dates are whole days in UTC.
 */
@RestController
@RequestMapping("/api/v1/repositories")
@Tag(name = "Metrics")
@SecurityRequirement(name = "apiKey")
@ApiResponse(responseCode = "200", description = "OK")
@ApiResponse(responseCode = "401", description = "Missing or invalid API key")
class MetricsController {

    private final PullRequestMetricsService metrics;
    private final Clock clock;

    MetricsController(PullRequestMetricsService metrics, Clock clock) {
        this.metrics = metrics;
        this.clock = clock;
    }

    @GetMapping
    @Operation(summary = "Repositories the GitHub App can access, with the state of their history import")
    List<RepositoryResponse> repositories() {
        return metrics.repositories().stream().map(RepositoryResponse::of).toList();
    }

    @GetMapping("/{owner}/{repo}/metrics/pull-requests")
    @Operation(summary = "Pull request metrics of a period")
    @ApiResponse(responseCode = "400", description = "Invalid period")
    @ApiResponse(responseCode = "404", description = "The App has no access to the repository")
    SummaryResponse summary(@PathVariable String owner, @PathVariable String repo,
            @Parameter(description = "First day; by default, 30 days before 'to'")
            @RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate from,
            @Parameter(description = "Day after the last one; by default, tomorrow. At most 366 days after 'from'")
            @RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate to) {
        return SummaryResponse.of(metrics.summary(owner, repo, period(from, to)));
    }

    @GetMapping("/{owner}/{repo}/metrics/pull-requests/trend")
    @Operation(summary = "Pull request metrics of a period by week or month",
            description = "Weeks start on Monday. The first and last parts can be shorter, to fit the period.")
    @ApiResponse(responseCode = "400", description = "Invalid period or interval")
    @ApiResponse(responseCode = "404", description = "The App has no access to the repository")
    TrendResponse trend(@PathVariable String owner, @PathVariable String repo,
            @Parameter(description = "First day; by default, 30 days before 'to'")
            @RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate from,
            @Parameter(description = "Day after the last one; by default, tomorrow. At most 366 days after 'from'")
            @RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "week") Interval interval) {
        Period period = period(from, to);
        return TrendResponse.of(metrics.trend(owner, repo, period, interval), period, interval);
    }

    private Period period(LocalDate from, LocalDate to) {
        return RequestedPeriod.of(from, to, LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC));
    }
}
