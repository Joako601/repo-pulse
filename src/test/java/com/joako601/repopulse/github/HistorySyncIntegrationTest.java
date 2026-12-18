package com.joako601.repopulse.github;

import static com.github.tomakehurst.wiremock.client.WireMock.absent;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.serverError;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static com.joako601.repopulse.support.GitHubPayloads.INSTALLATION_ID;
import static com.joako601.repopulse.support.GitHubPayloads.REPOSITORY_ID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.joako601.repopulse.github.application.CatalogStore;
import com.joako601.repopulse.github.application.HistorySyncService;
import com.joako601.repopulse.github.application.HistorySyncStore;
import com.joako601.repopulse.github.domain.Installation;
import com.joako601.repopulse.github.domain.Repository;
import com.joako601.repopulse.support.GitHubPayloads;
import com.joako601.repopulse.support.GraphQlHistory;
import com.joako601.repopulse.support.IntegrationTest;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class HistorySyncIntegrationTest extends IntegrationTest {

    @Autowired
    HistorySyncService historySync;

    @Autowired
    HistorySyncStore syncStore;

    @Autowired
    CatalogStore catalog;

    @BeforeEach
    void installApp() {
        catalog.saveInstallation(Installation.idOnly(INSTALLATION_ID));
        addRepository(REPOSITORY_ID, GitHubPayloads.REPO);
    }

    @Test
    void importsEveryPageUntilTheStartOfTheWindow() {
        stubPage(null, okJson(GraphQlHistory.page("PAGE-2",
                GraphQlHistory.mergedPr(3, daysAgo(400), daysAgo(1))
                        .withReviews(GraphQlHistory.review(900, "User", "hubot", "APPROVED", daysAgo(2))),
                GraphQlHistory.openPr(2, daysAgo(10), daysAgo(9)).readyAt(daysAgo(10)))));
        stubPage("PAGE-2", okJson(GraphQlHistory.page("PAGE-3",
                GraphQlHistory.openPr(1, daysAgo(300), daysAgo(200)),
                GraphQlHistory.openPr(0, daysAgo(500), daysAgo(499)))));

        historySync.enqueueNewRepositories();
        drain();

        // #0 is outside the window, so it is not stored and page 3 is never requested.
        assertThat(storedNumbers()).isEqualTo("1,2,3");
        assertThat(jdbc.sql("select count(*) from github_pull_request_review").query(Integer.class).single()).isOne();
        assertThat(isComplete()).isTrue();
        GITHUB.verify(2, postRequestedFor(urlEqualTo("/graphql")));
        // Importing must not touch the pull requests.
        GITHUB.verify(0, postRequestedFor(urlPathMatching("/repos/.*")));
        GITHUB.verify(0, getRequestedFor(anyUrl()));
        assertThat(historySync.syncNextPage()).as("nothing due until the next resync").isFalse();
    }

    @Test
    void resumesFromTheFailedPageWithASmallerOne() {
        stubPage(null, okJson(GraphQlHistory.page("PAGE-2", GraphQlHistory.openPr(2, daysAgo(3), daysAgo(2)))));
        stubPage("PAGE-2", serverError());
        historySync.enqueueNewRepositories();
        drain();

        assertThat(isComplete()).isFalse();
        assertThat(storedNumbers()).isEqualTo("2");
        assertThat(jdbc.sql("select attempts || ' ' || cursor from github_history_sync").query(String.class).single())
                .isEqualTo("1 PAGE-2");

        stubPage("PAGE-2", okJson(GraphQlHistory.page(null, GraphQlHistory.openPr(1, daysAgo(5), daysAgo(4)))));
        makeDue();
        drain();

        assertThat(storedNumbers()).isEqualTo("1,2");
        assertThat(isComplete()).isTrue();
        GITHUB.verify(1, postRequestedFor(urlEqualTo("/graphql"))
                .withRequestBody(matchingJsonPath("$.variables.cursor", absent())));
    }

    @Test
    void rateLimitPausesTheWholeInstallationWithoutCountingAsFailure() {
        addRepository(2002, "other-repo");
        Instant reset = Instant.now().plus(30, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.SECONDS);
        stubPage(null, okJson(GraphQlHistory.error("RATE_LIMITED", "API rate limit exceeded"))
                .withHeader("X-RateLimit-Remaining", "0")
                .withHeader("X-RateLimit-Reset", String.valueOf(reset.getEpochSecond())));

        historySync.enqueueNewRepositories();
        drain();

        GITHUB.verify(1, postRequestedFor(urlEqualTo("/graphql")));
        assertThat(jdbc.sql("select count(*) from github_history_sync where next_run_at = to_timestamp(:reset)"
                        + " and attempts = 0 and locked_until is null")
                .param("reset", reset.getEpochSecond()).query(Integer.class).single()).isEqualTo(2);
    }

    @Test
    void resyncReadsOnlyWhatChangedAndKeepsTheHistoryComplete() {
        stubPage(null, okJson(GraphQlHistory.page(null, GraphQlHistory.openPr(1, daysAgo(5), daysAgo(4)))));
        historySync.enqueueNewRepositories();
        drain();
        GITHUB.resetRequests();

        // A day later, #2 is new: its webhook was lost.
        String justNow = Instant.now().truncatedTo(ChronoUnit.SECONDS).toString();
        stubPage(null, okJson(GraphQlHistory.page("PAGE-2",
                GraphQlHistory.openPr(2, justNow, justNow), GraphQlHistory.openPr(1, daysAgo(5), daysAgo(4)))));
        makeDue();
        drain();

        assertThat(storedNumbers()).isEqualTo("1,2");
        assertThat(isComplete()).isTrue();
        GITHUB.verify(1, postRequestedFor(urlEqualTo("/graphql")));
    }

    @Test
    void aRepositoryIsClaimedByOneWorkerUntilItsLeaseExpires() {
        historySync.enqueueNewRepositories();
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);

        var first = syncStore.claimNext(now, now.plusSeconds(60)).orElseThrow();
        assertThat(syncStore.claimNext(now.plusSeconds(1), now.plusSeconds(61))).isEmpty();
        var second = syncStore.claimNext(now.plusSeconds(61), now.plusSeconds(121)).orElseThrow();

        // The first worker lost its claim: it can no longer save progress.
        assertThat(syncStore.advance(first, "STALE", now)).isFalse();
        assertThat(syncStore.advance(second, "PAGE-2", now)).isTrue();
    }

    @Test
    void suspendedInstallationsWaitAndAreImportedAgainAfterwards() {
        stubPage(null, okJson(GraphQlHistory.page(null)));
        historySync.enqueueNewRepositories();
        drain();

        deliver(GitHubPayloads.installation("suspend"));
        makeDue();
        assertThat(historySync.syncNextPage()).isFalse();

        deliver(GitHubPayloads.installation("unsuspend"));
        historySync.enqueueNewRepositories();
        assertThat(isComplete()).isFalse();
        assertThat(historySync.syncNextPage()).isTrue();
        assertThat(isComplete()).isTrue();
    }

    private void addRepository(long id, String name) {
        catalog.saveRepository(new Repository(id, INSTALLATION_ID, GitHubPayloads.OWNER, name, true, "main"));
    }

    private void drain() {
        for (int i = 0; i < 10 && historySync.syncNextPage(); i++) {
            // until nothing is due
        }
    }

    private void makeDue() {
        jdbc.sql("update github_history_sync set next_run_at = now() - interval '1 second'").update();
    }

    private void deliver(String installationPayload) {
        String delivery = UUID.randomUUID().toString();
        postWebhook("installation", delivery, installationPayload);
        await().atMost(Duration.ofSeconds(10)).until(() -> "PROCESSED".equals(inboxStatus(delivery))
                && jdbc.sql("select count(*) from event_publication").query(Integer.class).single() == 0);
    }

    private boolean isComplete() {
        return jdbc.sql("select completed_at is not null from github_history_sync").query(Boolean.class).single();
    }

    private String storedNumbers() {
        return jdbc.sql("select string_agg(number::text, ',' order by number) from github_pull_request")
                .query(String.class).single();
    }

    private static String daysAgo(int days) {
        return Instant.now().minus(days, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS).toString();
    }

    private static void stubPage(String cursor, ResponseDefinitionBuilder response) {
        GITHUB.stubFor(post(urlEqualTo("/graphql"))
                .withRequestBody(matchingJsonPath("$.variables.cursor", cursor == null ? absent() : equalTo(cursor)))
                .willReturn(response));
    }
}
