package com.joako601.repopulse.health.application;

import com.joako601.repopulse.changelog.ReleaseProgress;
import com.joako601.repopulse.changelog.ReleaseProgress.Progress;
import com.joako601.repopulse.github.DependencyAlerts;
import com.joako601.repopulse.github.DependencyAlerts.OpenAlerts;
import com.joako601.repopulse.github.DependencyAlerts.Severity;
import com.joako601.repopulse.github.GitHubApiException;
import com.joako601.repopulse.github.GitHubRateLimitedException;
import com.joako601.repopulse.github.IssueCatalog;
import com.joako601.repopulse.github.IssueCatalog.CatalogIssue;
import com.joako601.repopulse.github.PullRequestCatalog;
import com.joako601.repopulse.github.PullRequestCatalog.CatalogRepository;
import com.joako601.repopulse.github.PullRequestCatalog.ImportStatus;
import com.joako601.repopulse.github.RepositoryChecks;
import com.joako601.repopulse.github.RepositoryChecks.CheckState;
import com.joako601.repopulse.github.RepositoryChecks.Checks;
import com.joako601.repopulse.health.config.HealthProperties;
import com.joako601.repopulse.health.domain.HealthReport;
import com.joako601.repopulse.health.domain.HealthRules;
import com.joako601.repopulse.health.domain.HealthStatus;
import com.joako601.repopulse.health.domain.Indicator;
import com.joako601.repopulse.health.domain.IndicatorType;
import com.joako601.repopulse.metrics.PullRequestFlow;
import com.joako601.repopulse.metrics.PullRequestFlow.Flow;
import com.joako601.repopulse.shared.ConventionalTitle;
import com.joako601.repopulse.shared.DurationSummary;
import com.joako601.repopulse.shared.Period;
import com.joako601.repopulse.shared.PullRequestSize;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executors;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Use case: how a repository is doing.
 *
 * <p>Pull requests and issues come from the local database; releases, CI and dependency alerts are read
 * from GitHub at that moment. If GitHub cannot answer one of them, for example because the App lacks its
 * permission, only its indicators are unknown.
 */
@Service
public class RepositoryHealthService {

    private static final Logger log = LoggerFactory.getLogger(RepositoryHealthService.class);

    private final PullRequestCatalog pullRequests;
    private final IssueCatalog issues;
    private final PullRequestFlow flow;
    private final ReleaseProgress releases;
    private final RepositoryChecks checks;
    private final DependencyAlerts alerts;
    private final HealthRules rules;
    private final HealthProperties properties;
    private final Clock clock;

    public RepositoryHealthService(PullRequestCatalog pullRequests, IssueCatalog issues, PullRequestFlow flow,
            ReleaseProgress releases, RepositoryChecks checks, DependencyAlerts alerts, HealthRules rules,
            HealthProperties properties, Clock clock) {
        this.pullRequests = pullRequests;
        this.issues = issues;
        this.flow = flow;
        this.releases = releases;
        this.checks = checks;
        this.alerts = alerts;
        this.rules = rules;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * @param period for the indicators that look at past activity; the others describe this moment
     * @throws RepositoryNotFoundException if the App has no access to the repository
     * @throws GitHubRateLimitedException  if GitHub's quota is exhausted
     */
    public Health check(String owner, String name, Period period) {
        CatalogRepository repository = pullRequests.findRepository(owner, name)
                .orElseThrow(() -> new RepositoryNotFoundException(owner, name));
        ImportStatus issueImport = issues.importStatus(repository.id());
        Instant now = clock.instant();

        List<Indicator> indicators = new ArrayList<>();
        indicators.addAll(repository.importStatus() == ImportStatus.COMPLETE ? pullRequests(repository, period, now)
                : unknown("Past pull requests have not been imported yet", IndicatorType.TIME_TO_MERGE,
                        IndicatorType.TIME_TO_FIRST_REVIEW, IndicatorType.MERGED_WITHOUT_REVIEW,
                        IndicatorType.LARGE_PULL_REQUESTS, IndicatorType.STALE_PULL_REQUESTS,
                        IndicatorType.CONVENTIONAL_TITLES));
        indicators.addAll(issueImport == ImportStatus.COMPLETE ? issues(repository, period, now)
                : unknown("Past issues have not been imported yet", IndicatorType.TIME_TO_FIRST_RESPONSE,
                        IndicatorType.UNANSWERED_ISSUES));
        indicators.add(historyImport(repository.importStatus(), issueImport));
        indicators.addAll(atTheSameTime(List.of(
                () -> ask(repository, "Contents", () -> releases(repository, now), IndicatorType.UNRELEASED_CHANGES),
                () -> ask(repository, "Checks and Commit statuses", () -> checks(repository),
                        IndicatorType.DEFAULT_BRANCH_CHECKS, IndicatorType.FAILING_PULL_REQUESTS),
                () -> ask(repository, "Dependabot alerts", () -> dependencies(repository),
                        IndicatorType.DEPENDENCY_ALERTS))));
        return new Health(repository.ref().fullName(), now, HealthReport.of(indicators));
    }

    private List<Indicator> pullRequests(CatalogRepository repository, Period period, Instant now) {
        Flow current = flow.of(repository.id(), period);
        List<String> titles = pullRequests.findMergedTitles(repository.id(), period.start(), period.end());
        int conventional = (int) titles.stream().filter(title -> ConventionalTitle.parse(title).isPresent()).count();
        int sized = current.mergedBySize().values().stream().mapToInt(Integer::intValue).sum();
        int large = current.mergedBySize().getOrDefault(PullRequestSize.L, 0)
                + current.mergedBySize().getOrDefault(PullRequestSize.XL, 0);
        return List.of(
                median(IndicatorType.TIME_TO_MERGE, current.timeToMerge()),
                median(IndicatorType.TIME_TO_FIRST_REVIEW, current.timeToFirstReview()),
                rules.percentage(IndicatorType.MERGED_WITHOUT_REVIEW, current.mergedWithoutReview(), current.merged()),
                rules.percentage(IndicatorType.LARGE_PULL_REQUESTS, large, sized),
                rules.percentage(IndicatorType.CONVENTIONAL_TITLES, conventional, titles.size()),
                rules.count(IndicatorType.STALE_PULL_REQUESTS, pullRequests.countOpenPullRequestsNotUpdatedSince(
                        repository.id(), now.minus(properties.staleAfter())), null));
    }

    private List<Indicator> issues(CatalogRepository repository, Period period, Instant now) {
        List<Duration> responseTimes = issues.findIssuesOpenedIn(repository.id(), period.start(), period.end()).stream()
                .filter(issue -> issue.firstResponseAt() != null)
                .map(issue -> Duration.between(issue.openedAt(), issue.firstResponseAt()))
                .toList();
        Instant limit = now.minus(properties.unansweredAfter());
        long unanswered = issues.findOpenIssues(repository.id()).stream()
                .filter(issue -> issue.firstResponseAt() == null)
                .map(CatalogIssue::openedAt)
                .filter(limit::isAfter)
                .count();
        return List.of(
                median(IndicatorType.TIME_TO_FIRST_RESPONSE, DurationSummary.of(responseTimes)),
                rules.count(IndicatorType.UNANSWERED_ISSUES, (int) unanswered, null));
    }

    private Indicator historyImport(ImportStatus pullRequestImport, ImportStatus issueImport) {
        List<ImportStatus> both = List.of(pullRequestImport, issueImport);
        HealthStatus status = both.contains(ImportStatus.FAILING) ? HealthStatus.CRITICAL
                : both.contains(ImportStatus.IMPORTING) ? HealthStatus.WARNING : HealthStatus.GOOD;
        return rules.fixed(IndicatorType.HISTORY_IMPORT, status, null,
                "Pull requests: %s, issues: %s".formatted(pullRequestImport, issueImport));
    }

    private List<Indicator> releases(CatalogRepository repository, Instant now) {
        Progress progress = releases.of(repository);
        if (progress.lastVersion() == null) {
            return List.of(rules.unknown(IndicatorType.UNRELEASED_CHANGES, "There is no version yet"));
        }
        if (progress.unreleasedChanges() == 0) {
            return List.of(rules.days(IndicatorType.UNRELEASED_CHANGES, Duration.ZERO,
                    "Nothing new since " + progress.lastVersion()));
        }
        return List.of(rules.days(IndicatorType.UNRELEASED_CHANGES, Duration.between(progress.lastReleasedAt(), now),
                "%d %s since %s".formatted(progress.unreleasedChanges(),
                        progress.unreleasedChanges() == 1 ? "change" : "changes", progress.lastVersion())));
    }

    private List<Indicator> checks(CatalogRepository repository) {
        Checks current = checks.current(repository.ref());
        int failing = (int) current.openPullRequests().stream().filter(pr -> pr.state() == CheckState.FAILURE).count();
        int looked = current.openPullRequests().size();
        return List.of(
                switch (current.defaultBranch()) {
                    case SUCCESS -> defaultBranch(HealthStatus.GOOD, "Passing");
                    case PENDING -> defaultBranch(HealthStatus.WARNING, "Still running or waiting");
                    case FAILURE -> defaultBranch(HealthStatus.CRITICAL, "Failing");
                    case NONE -> defaultBranch(HealthStatus.UNKNOWN, "The last commit has no checks");
                },
                rules.count(IndicatorType.FAILING_PULL_REQUESTS, failing, current.openCount() <= looked ? null
                        : "Only the %d most recently updated of %d were checked".formatted(looked, current.openCount())));
    }

    private Indicator defaultBranch(HealthStatus status, String detail) {
        return rules.fixed(IndicatorType.DEFAULT_BRANCH_CHECKS, status, null, detail);
    }

    private List<Indicator> dependencies(CatalogRepository repository) {
        OpenAlerts open = alerts.open(repository.ref());
        if (!open.enabled()) {
            return List.of(rules.fixed(IndicatorType.DEPENDENCY_ALERTS, HealthStatus.WARNING, null,
                    "Dependencies are not being checked: Dependabot alerts are off"));
        }
        int critical = open.bySeverity().get(Severity.CRITICAL);
        int high = open.bySeverity().get(Severity.HIGH);
        int medium = open.bySeverity().get(Severity.MEDIUM);
        int low = open.bySeverity().get(Severity.LOW);
        HealthStatus status = critical > 0 ? HealthStatus.CRITICAL : high > 0 ? HealthStatus.WARNING : HealthStatus.GOOD;
        return List.of(rules.fixed(IndicatorType.DEPENDENCY_ALERTS, status, (double) critical + high + medium + low,
                "%d critical, %d high, %d medium, %d low".formatted(critical, high, medium, low)));
    }

    private Indicator median(IndicatorType type, DurationSummary durations) {
        return rules.median(type, durations.count(), durations.median());
    }

    /** Most of the time goes in waiting for GitHub, so the sources do not wait for each other. */
    private static List<Indicator> atTheSameTime(List<Supplier<List<Indicator>>> sources) {
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<CompletableFuture<List<Indicator>>> answers = sources.stream()
                    .map(source -> CompletableFuture.supplyAsync(source, executor))
                    .toList();
            return answers.stream().flatMap(answer -> answer.join().stream()).toList();
        } catch (CompletionException e) {
            throw e.getCause() instanceof RuntimeException cause ? cause : e;
        }
    }

    /** A rate limit is not caught: it affects every request, and the caller can be told when to retry. */
    private List<Indicator> ask(CatalogRepository repository, String permission, Supplier<List<Indicator>> source,
            IndicatorType... types) {
        try {
            return source.get();
        } catch (GitHubRateLimitedException e) {
            throw e;
        } catch (GitHubApiException e) {
            log.warn("Health of {} is missing {}: {}", repository.ref().fullName(), List.of(types), e.getMessage());
            return unknown(e.statusCode() == 403 ? "GitHub denied access: check that the App has the " + permission + " permission"
                    : "GitHub could not answer", types);
        }
    }

    private List<Indicator> unknown(String reason, IndicatorType... types) {
        return Stream.of(types).map(type -> rules.unknown(type, reason)).toList();
    }

    public record Health(String repository, Instant checkedAt, HealthReport report) {
    }
}
