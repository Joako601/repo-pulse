package com.joako601.repopulse.metrics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;

import com.joako601.repopulse.TestcontainersConfiguration;
import com.joako601.repopulse.github.PullRequestCatalog;
import com.joako601.repopulse.github.PullRequestCatalog.CatalogPullRequest;
import com.joako601.repopulse.github.PullRequestCatalog.CatalogRepository;
import com.joako601.repopulse.github.PullRequestCatalog.ImportStatus;
import com.joako601.repopulse.metrics.application.PullRequestMetricsService;
import com.joako601.repopulse.metrics.domain.Period;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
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
 * Boots only the metrics module: it needs nothing from github but its public catalog port.
 */
@ApplicationModuleTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class MetricsModuleTests {

    @MockitoBean
    PullRequestCatalog catalog;

    @Autowired
    PullRequestMetricsService metrics;

    @TestConfiguration
    static class ClockConfiguration {

        /** Normally provided by the shared module, which this test does not start. */
        @Bean
        Clock clock() {
            return Clock.systemUTC();
        }
    }

    @Test
    void calculatesFromTheCatalogPort() {
        var period = new Period(LocalDate.parse("2026-11-01"), LocalDate.parse("2026-12-01"));
        Instant opened = Instant.parse("2026-11-02T10:00:00Z");
        given(catalog.findRepository("octo-org", "hello-world")).willReturn(Optional.of(new CatalogRepository(
                1, 42, "octo-org", "hello-world", true, ImportStatus.COMPLETE, period.start(), period.end())));
        given(catalog.findPullRequestsActiveIn(1, period.start(), period.end())).willReturn(List.of(
                new CatalogPullRequest(7, null, opened, null, null, null, null, null, List.of())));

        var summary = metrics.summary("octo-org", "hello-world", period);

        assertThat(summary.coverage().complete()).isTrue();
        assertThat(summary.metrics().opened()).isEqualTo(1);
    }
}
