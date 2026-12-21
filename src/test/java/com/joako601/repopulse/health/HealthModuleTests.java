package com.joako601.repopulse.health;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;

import com.joako601.repopulse.TestcontainersConfiguration;
import com.joako601.repopulse.changelog.ReleaseProgress;
import com.joako601.repopulse.changelog.ReleaseProgress.Progress;
import com.joako601.repopulse.github.DependencyAlerts;
import com.joako601.repopulse.github.DependencyAlerts.OpenAlerts;
import com.joako601.repopulse.github.GitHubApiException;
import com.joako601.repopulse.github.IssueCatalog;
import com.joako601.repopulse.github.PullRequestCatalog;
import com.joako601.repopulse.github.PullRequestCatalog.CatalogRepository;
import com.joako601.repopulse.github.PullRequestCatalog.ImportStatus;
import com.joako601.repopulse.github.RepositoryChecks;
import com.joako601.repopulse.health.application.RepositoryHealthService;
import com.joako601.repopulse.health.domain.HealthStatus;
import com.joako601.repopulse.health.domain.Indicator;
import com.joako601.repopulse.health.domain.IndicatorType;
import com.joako601.repopulse.metrics.PullRequestFlow;
import com.joako601.repopulse.metrics.PullRequestFlow.Flow;
import com.joako601.repopulse.shared.DurationSummary;
import com.joako601.repopulse.shared.Period;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.modulith.test.ApplicationModuleTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Boots only the health module: it needs nothing from others but the public ports of github, metrics and
 * changelog.
 */
@ApplicationModuleTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class HealthModuleTests {

    @MockitoBean
    PullRequestCatalog pullRequests;

    @MockitoBean
    IssueCatalog issues;

    @MockitoBean
    RepositoryChecks checks;

    @MockitoBean
    DependencyAlerts alerts;

    @MockitoBean
    PullRequestFlow flow;

    @MockitoBean
    ReleaseProgress releases;

    @Autowired
    RepositoryHealthService health;

    @TestConfiguration
    static class ClockConfiguration {

        /** Normally provided by the shared module, which this test does not start. */
        @Bean
        Clock clock() {
            return Clock.systemUTC();
        }
    }

    @Test
    void ratesWhatThePortsAnswer() {
        given(pullRequests.findRepository("octo-org", "hello-world")).willReturn(Optional.of(new CatalogRepository(
                1, 42, "octo-org", "hello-world", true, ImportStatus.COMPLETE, Instant.EPOCH, Instant.EPOCH)));
        given(issues.importStatus(1)).willReturn(ImportStatus.COMPLETE);
        var threeDays = DurationSummary.of(Collections.nCopies(5, Duration.ofDays(3)));
        given(flow.of(anyLong(), any())).willReturn(new Flow(5, 0, threeDays, DurationSummary.of(List.of()), Map.of()));
        given(releases.of(any())).willReturn(new Progress(null, null, 2));
        given(checks.current(any())).willThrow(new GitHubApiException(502, "Bad gateway"));
        given(alerts.open(any())).willReturn(new OpenAlerts(false, Map.of()));

        var report = health.check("octo-org", "hello-world",
                new Period(LocalDate.parse("2026-11-01"), LocalDate.parse("2026-12-01"))).report();

        assertThat(report.status()).isEqualTo(HealthStatus.WARNING);
        assertThat(report.indicators()).extracting(Indicator::type).containsExactly(IndicatorType.values());
        assertThat(report.indicators()).filteredOn(indicator -> indicator.status() == HealthStatus.WARNING)
                .extracting(Indicator::type).containsExactly(IndicatorType.TIME_TO_MERGE, IndicatorType.DEPENDENCY_ALERTS);
    }
}
