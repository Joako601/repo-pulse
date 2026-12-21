package com.joako601.repopulse.health.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.mock;

import com.joako601.repopulse.changelog.ReleaseProgress;
import com.joako601.repopulse.changelog.ReleaseProgress.Progress;
import com.joako601.repopulse.github.DependencyAlerts;
import com.joako601.repopulse.github.DependencyAlerts.OpenAlerts;
import com.joako601.repopulse.github.DependencyAlerts.Severity;
import com.joako601.repopulse.github.GitHubRateLimitedException;
import com.joako601.repopulse.github.IssueCatalog;
import com.joako601.repopulse.github.IssueCatalog.CatalogIssue;
import com.joako601.repopulse.github.PullRequestCatalog;
import com.joako601.repopulse.github.PullRequestCatalog.CatalogRepository;
import com.joako601.repopulse.github.PullRequestCatalog.ImportStatus;
import com.joako601.repopulse.github.RepositoryChecks;
import com.joako601.repopulse.github.RepositoryChecks.CheckState;
import com.joako601.repopulse.github.RepositoryChecks.Checks;
import com.joako601.repopulse.github.RepositoryChecks.PullRequestChecks;
import com.joako601.repopulse.health.config.HealthProperties;
import com.joako601.repopulse.health.domain.HealthReport;
import com.joako601.repopulse.health.domain.HealthStatus;
import com.joako601.repopulse.health.domain.Indicator;
import com.joako601.repopulse.health.domain.IndicatorType;
import com.joako601.repopulse.metrics.PullRequestFlow;
import com.joako601.repopulse.metrics.PullRequestFlow.Flow;
import com.joako601.repopulse.shared.DurationSummary;
import com.joako601.repopulse.shared.Period;
import com.joako601.repopulse.shared.PullRequestSize;
import com.joako601.repopulse.support.MutableClock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

/** How each measurement is rated, with the default limits. The integration test covers where they come from. */
class RepositoryHealthServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-01T12:00:00Z");
    private static final Period NOVEMBER = new Period(LocalDate.parse("2026-11-01"), LocalDate.parse("2026-12-01"));
    private static final Set<IndicatorType> FROM_PULL_REQUESTS = Set.of(IndicatorType.TIME_TO_MERGE,
            IndicatorType.TIME_TO_FIRST_REVIEW, IndicatorType.MERGED_WITHOUT_REVIEW, IndicatorType.LARGE_PULL_REQUESTS,
            IndicatorType.STALE_PULL_REQUESTS, IndicatorType.CONVENTIONAL_TITLES);
    private static final Set<IndicatorType> FROM_ISSUES =
            Set.of(IndicatorType.TIME_TO_FIRST_RESPONSE, IndicatorType.UNANSWERED_ISSUES);

    private final PullRequestCatalog pullRequests = mock(PullRequestCatalog.class);
    private final IssueCatalog issues = mock(IssueCatalog.class);
    private final PullRequestFlow flow = mock(PullRequestFlow.class);
    private final ReleaseProgress releases = mock(ReleaseProgress.class);
    private final RepositoryChecks checks = mock(RepositoryChecks.class);
    private final DependencyAlerts alerts = mock(DependencyAlerts.class);
    private RepositoryHealthService health;

    @BeforeEach
    void quietRepository() {
        HealthProperties properties = new Binder(new MapConfigurationPropertySource())
                .bindOrCreate("app.health", HealthProperties.class);
        health = new RepositoryHealthService(pullRequests, issues, flow, releases, checks, alerts, properties.rules(),
                properties, new MutableClock(NOW));
        imports(ImportStatus.COMPLETE, ImportStatus.COMPLETE);
        flow(0, 0, Map.of());
        given(releases.of(any())).willReturn(new Progress("v1.0.0", null, 0));
        given(checks.current(any())).willReturn(new Checks(CheckState.SUCCESS, List.of(), 0));
        alerts(true, 0, 0, 0, 0);
    }

    @Test
    void aRepositoryWithoutActivityLacksOnlyMediansAndPercentages() {
        assertThat(check().indicators()).hasSize(13).extracting(Indicator::type).containsExactly(IndicatorType.values());
        assertThat(check().indicators()).filteredOn(indicator -> indicator.status() == HealthStatus.UNKNOWN)
                .extracting(Indicator::type).containsExactly(IndicatorType.TIME_TO_MERGE,
                        IndicatorType.TIME_TO_FIRST_REVIEW, IndicatorType.MERGED_WITHOUT_REVIEW,
                        IndicatorType.LARGE_PULL_REQUESTS, IndicatorType.CONVENTIONAL_TITLES,
                        IndicatorType.TIME_TO_FIRST_RESPONSE);
        assertThat(check().status()).isEqualTo(HealthStatus.GOOD);
    }

    @ParameterizedTest
    @CsvSource({
            "IMPORTING, COMPLETE,  WARNING",
            "COMPLETE,  IMPORTING, WARNING",
            "FAILING,   COMPLETE,  CRITICAL",
            "COMPLETE,  FAILING,   CRITICAL",
            "IMPORTING, FAILING,   CRITICAL" })
    void anIncompleteImportHidesOnlyItsOwnIndicators(ImportStatus pullRequestImport, ImportStatus issueImport,
            HealthStatus expected) {
        imports(pullRequestImport, issueImport);

        assertThat(indicator(IndicatorType.HISTORY_IMPORT).status()).isEqualTo(expected);
        assertThat(check().status()).isEqualTo(expected);
        assertNotImported(FROM_PULL_REQUESTS, pullRequestImport != ImportStatus.COMPLETE);
        assertNotImported(FROM_ISSUES, issueImport != ImportStatus.COMPLETE);
    }

    private void assertNotImported(Set<IndicatorType> types, boolean expected) {
        assertThat(check().indicators()).filteredOn(indicator -> types.contains(indicator.type())).hasSameSizeAs(types)
                .allSatisfy(indicator -> assertThat(indicator.status() == HealthStatus.UNKNOWN
                        && indicator.detail().contains("not been imported")).isEqualTo(expected));
    }

    @Test
    void countsLargePullRequestsAmongThoseOfKnownSize() {
        flow(10, 3, Map.of(PullRequestSize.XS, 3, PullRequestSize.M, 2, PullRequestSize.L, 1, PullRequestSize.XL, 2));

        assertThat(indicator(IndicatorType.LARGE_PULL_REQUESTS)).satisfies(indicator -> {
            assertThat(indicator.value()).isEqualTo(37.5);
            assertThat(indicator.status()).isEqualTo(HealthStatus.WARNING);
            assertThat(indicator.detail()).isEqualTo("3 of 8");
        });
        assertThat(indicator(IndicatorType.MERGED_WITHOUT_REVIEW).value()).isEqualTo(30.0);
    }

    @Test
    void anIssueIsUnansweredOnceTheTimeHasPassed() {
        Instant limit = NOW.minus(Duration.ofDays(7));
        given(issues.findOpenIssues(1)).willReturn(List.of(
                new CatalogIssue(1, limit.minusSeconds(1), null, null),
                new CatalogIssue(2, limit.minusSeconds(1), null, limit),
                new CatalogIssue(3, limit.plusSeconds(1), null, null)));

        assertThat(indicator(IndicatorType.UNANSWERED_ISSUES)).satisfies(indicator -> {
            assertThat(indicator.value()).isEqualTo(1.0);
            assertThat(indicator.status()).isEqualTo(HealthStatus.WARNING);
        });
    }

    @Test
    void timeToFirstResponseNeedsEnoughAnsweredIssues() {
        Instant opened = Instant.parse("2026-11-10T00:00:00Z");
        var fourAnswered = IntStream.rangeClosed(1, 5)
                .mapToObj(i -> new CatalogIssue(i, opened, null, i == 5 ? null : opened.plus(Duration.ofHours(i)))).toList();
        given(issues.findIssuesOpenedIn(1, NOVEMBER.start(), NOVEMBER.end())).willReturn(fourAnswered);
        assertThat(indicator(IndicatorType.TIME_TO_FIRST_RESPONSE).detail()).isEqualTo("Not enough data: 4 of at least 5");

        given(issues.findIssuesOpenedIn(1, NOVEMBER.start(), NOVEMBER.end())).willReturn(IntStream.rangeClosed(1, 5)
                .mapToObj(i -> new CatalogIssue(i, opened, null, opened.plus(Duration.ofHours(20 * i)))).toList());
        assertThat(indicator(IndicatorType.TIME_TO_FIRST_RESPONSE)).satisfies(indicator -> {
            assertThat(indicator.value()).isEqualTo(60.0);
            assertThat(indicator.status()).isEqualTo(HealthStatus.WARNING);
        });
    }

    @ParameterizedTest
    @CsvSource({ "P30D, 30, GOOD", "P30DT1M, 30.0007, WARNING", "P90D, 90, WARNING", "P90DT1M, 90.0007, CRITICAL" })
    void unreleasedChangesAreBeyondALimitRightAfterIt(Duration elapsed, double days, HealthStatus expected) {
        given(releases.of(any())).willReturn(new Progress("v1.0.0", NOW.minus(elapsed), 3));

        assertThat(indicator(IndicatorType.UNRELEASED_CHANGES)).satisfies(indicator -> {
            assertThat(indicator.status()).isEqualTo(expected);
            assertThat(indicator.value()).isCloseTo(days, within(0.0001));
        });
    }

    @ParameterizedTest
    @CsvSource({ "1, 1 change since v1.0.0", "2, 2 changes since v1.0.0" })
    void saysHowManyChangesAreUnreleased(int changes, String expected) {
        given(releases.of(any())).willReturn(new Progress("v1.0.0", NOW.minus(Duration.ofDays(1)), changes));

        assertThat(indicator(IndicatorType.UNRELEASED_CHANGES).detail()).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource({ "SUCCESS,GOOD", "PENDING,WARNING", "FAILURE,CRITICAL", "NONE,UNKNOWN" })
    void ratesTheChecksOfTheDefaultBranch(CheckState state, HealthStatus expected) {
        given(checks.current(any())).willReturn(new Checks(state, List.of(), 0));

        assertThat(indicator(IndicatorType.DEFAULT_BRANCH_CHECKS)).satisfies(indicator -> {
            assertThat(indicator.status()).isEqualTo(expected);
            assertThat(indicator.value()).isNull();
            assertThat(indicator.detail()).isNotBlank();
        });
    }

    @Test
    void countsOnlyFailingPullRequestsAndSaysWhenSomeWereNotLookedAt() {
        var some = List.of(new PullRequestChecks(1, CheckState.FAILURE), new PullRequestChecks(2, CheckState.PENDING),
                new PullRequestChecks(3, CheckState.NONE), new PullRequestChecks(4, CheckState.SUCCESS));
        given(checks.current(any())).willReturn(new Checks(CheckState.SUCCESS, some, 4));
        assertThat(indicator(IndicatorType.FAILING_PULL_REQUESTS)).satisfies(indicator -> {
            assertThat(indicator.value()).isEqualTo(1.0);
            assertThat(indicator.status()).isEqualTo(HealthStatus.WARNING);
            assertThat(indicator.detail()).isNull();
        });

        given(checks.current(any())).willReturn(new Checks(CheckState.SUCCESS,
                Collections.nCopies(5, new PullRequestChecks(1, CheckState.FAILURE)), 130));
        assertThat(indicator(IndicatorType.FAILING_PULL_REQUESTS)).satisfies(indicator -> {
            assertThat(indicator.status()).isEqualTo(HealthStatus.CRITICAL);
            assertThat(indicator.detail()).contains("5").contains("130");
        });
    }

    @ParameterizedTest
    @CsvSource({ "0,0,3,2,5,GOOD", "0,1,0,0,1,WARNING", "1,1,0,4,6,CRITICAL", "0,0,0,0,0,GOOD" })
    void ratesAlertsByTheirWorstSeverity(int critical, int high, int medium, int low, double total, HealthStatus expected) {
        alerts(true, critical, high, medium, low);

        assertThat(indicator(IndicatorType.DEPENDENCY_ALERTS)).satisfies(indicator -> {
            assertThat(indicator.status()).isEqualTo(expected);
            assertThat(indicator.value()).isEqualTo(total);
            assertThat(indicator.detail())
                    .isEqualTo("%d critical, %d high, %d medium, %d low".formatted(critical, high, medium, low));
        });
    }

    @Test
    void theSourcesOfGitHubDoNotWaitForEachOther() {
        // Each one answers only once the three have been asked: one after another, the first would time out.
        var allAsked = new CyclicBarrier(3);
        given(releases.of(any())).willAnswer(call -> {
            allAsked.await(10, TimeUnit.SECONDS);
            return new Progress("v1.0.0", null, 0);
        });
        given(checks.current(any())).willAnswer(call -> {
            allAsked.await(10, TimeUnit.SECONDS);
            return new Checks(CheckState.SUCCESS, List.of(), 0);
        });
        given(alerts.open(any())).willAnswer(call -> {
            allAsked.await(10, TimeUnit.SECONDS);
            return new OpenAlerts(false, Map.of());
        });

        HealthReport report = check();

        assertThat(report.indicators()).extracting(Indicator::type).containsExactly(IndicatorType.values());
        assertThat(report.status()).as("from the alerts").isEqualTo(HealthStatus.WARNING);
    }

    @ParameterizedTest
    @ValueSource(ints = { 0, 1, 2 })
    void aRateLimitOrAnUnexpectedErrorReachesTheCallerAsItIs(int source) {
        for (RuntimeException failure : List.of(new GitHubRateLimitedException(429, NOW.plusSeconds(60)),
                new IllegalStateException("unexpected"))) {
            switch (source) {
                case 0 -> willThrow(failure).given(releases).of(any());
                case 1 -> willThrow(failure).given(checks).current(any());
                default -> willThrow(failure).given(alerts).open(any());
            }

            assertThatThrownBy(this::check).isSameAs(failure);
        }
    }

    @Test
    void anUnknownRepositoryIsNotAvailable() {
        assertThatExceptionOfType(RepositoryNotFoundException.class)
                .isThrownBy(() -> health.check("octo-org", "other", NOVEMBER));
    }

    private HealthReport check() {
        return health.check("octo-org", "hello-world", NOVEMBER).report();
    }

    private Indicator indicator(IndicatorType type) {
        return check().indicators().stream().filter(indicator -> indicator.type() == type).findFirst().orElseThrow();
    }

    private void imports(ImportStatus pullRequestImport, ImportStatus issueImport) {
        given(pullRequests.findRepository("octo-org", "hello-world")).willReturn(Optional.of(new CatalogRepository(
                1, 42, "octo-org", "hello-world", true, pullRequestImport, Instant.EPOCH, null)));
        given(issues.importStatus(1)).willReturn(issueImport);
    }

    private void flow(int merged, int withoutReview, Map<PullRequestSize, Integer> bySize) {
        var none = DurationSummary.of(List.of());
        given(flow.of(anyLong(), any())).willReturn(new Flow(merged, withoutReview, none, none, bySize));
    }

    private void alerts(boolean enabled, int critical, int high, int medium, int low) {
        given(alerts.open(any())).willReturn(new OpenAlerts(enabled, Map.of(Severity.CRITICAL, critical,
                Severity.HIGH, high, Severity.MEDIUM, medium, Severity.LOW, low)));
    }
}
