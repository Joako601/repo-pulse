package com.joako601.repopulse.changelog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

import com.joako601.repopulse.TestcontainersConfiguration;
import com.joako601.repopulse.changelog.application.DraftReleaseService;
import com.joako601.repopulse.changelog.application.DraftStore;
import com.joako601.repopulse.github.GitHubReleases;
import com.joako601.repopulse.github.GitHubReleases.DraftContent;
import com.joako601.repopulse.github.GitHubReleases.Release;
import com.joako601.repopulse.github.PullRequestCatalog;
import com.joako601.repopulse.github.PullRequestCatalog.CatalogMergedPullRequest;
import com.joako601.repopulse.github.PullRequestCatalog.CatalogRepository;
import com.joako601.repopulse.github.PullRequestCatalog.ImportStatus;
import com.joako601.repopulse.github.PullRequestMerged;
import com.joako601.repopulse.shared.RepositoryRef;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.modulith.test.ApplicationModuleTest;
import org.springframework.modulith.test.Scenario;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Boots only the changelog module: it needs nothing from others beyond github's public ports and event.
 */
@ApplicationModuleTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class ChangelogModuleTests {

    private static final RepositoryRef REPO = new RepositoryRef(42, "octo-org", "hello-world");

    @MockitoBean
    GitHubReleases releases;

    @MockitoBean
    PullRequestCatalog catalog;

    @Autowired
    DraftReleaseService draftReleases;

    @Autowired
    DraftStore drafts;

    @TestConfiguration
    static class ClockConfiguration {

        /** Normally provided by the shared module, which this test does not start. */
        @Bean
        Clock clock() {
            return Clock.systemUTC();
        }
    }

    @Test
    void mergeLeadsToADraft(Scenario scenario) {
        given(catalog.findRepository(1)).willReturn(Optional.of(new CatalogRepository(1, 42, "octo-org", "hello-world",
                true, ImportStatus.COMPLETE, Instant.EPOCH, Instant.EPOCH)));
        given(catalog.findMergedPullRequests(1, "main")).willReturn(
                List.of(new CatalogMergedPullRequest(7, "feat: start", false, "c1")));
        given(releases.defaultBranch(REPO)).willReturn("main");
        given(releases.headCommit(REPO, "main")).willReturn("c1");
        given(releases.createDraft(any(), any())).willReturn(
                new Release(50, "v0.1.0", "v0.1.0", "", "c1", true, true, null));

        scenario.publish(new PullRequestMerged(1, REPO, 7, true))
                .andWaitForStateChange(draftReleases::updateNext)
                .andVerify(updated -> {
                    var content = ArgumentCaptor.forClass(DraftContent.class);
                    verify(releases).createDraft(any(), content.capture());
                    assertThat(content.getValue().tagName()).isEqualTo("v0.1.0");
                    assertThat(content.getValue().body()).contains("- start (#7)");
                });
    }

    @Test
    void aMergeDuringAnUpdateIsNotLostAndAWorkerThatLostItsLeaseSavesNothing() {
        Instant start = Instant.parse("2026-12-01T00:00:00Z");
        drafts.requestUpdate(2, start, start);
        var first = drafts.claimNext(start, start.plusSeconds(60)).orElseThrow();
        assertThat(drafts.claimNext(start, start.plusSeconds(60))).as("already claimed").isEmpty();

        drafts.requestUpdate(2, start.plusSeconds(1), start.plusSeconds(31));
        drafts.complete(first, 50L);
        var second = drafts.claimNext(start.plusSeconds(1), start.plusSeconds(61)).orElseThrow();
        assertThat(second.releaseId()).isEqualTo(50);

        var takenOver = drafts.claimNext(start.plusSeconds(61), start.plusSeconds(121)).orElseThrow();
        drafts.complete(second, 99L);
        drafts.complete(takenOver, 50L);
        assertThat(drafts.claimNext(start.plusSeconds(500), start.plusSeconds(560))).isEmpty();

        drafts.requestUpdate(2, start.plusSeconds(500), start.plusSeconds(500));
        var last = drafts.claimNext(start.plusSeconds(500), start.plusSeconds(560)).orElseThrow();
        assertThat(last.releaseId()).isEqualTo(50);
        drafts.complete(last, 50L);
    }
}
