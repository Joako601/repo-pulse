package com.joako601.repopulse.github;

import static com.github.tomakehurst.wiremock.client.WireMock.absent;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.serverError;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static com.joako601.repopulse.github.application.HistoryKind.ISSUES;
import static com.joako601.repopulse.github.application.HistoryKind.PULL_REQUESTS;
import static com.joako601.repopulse.support.GitHubPayloads.INSTALLATION_ID;
import static com.joako601.repopulse.support.GitHubPayloads.REPOSITORY_ID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.matching.RequestPatternBuilder;
import com.joako601.repopulse.github.PullRequestCatalog.ImportStatus;
import com.joako601.repopulse.github.application.CatalogStore;
import com.joako601.repopulse.github.application.HistoryKind;
import com.joako601.repopulse.github.application.HistorySyncService;
import com.joako601.repopulse.github.application.HistorySyncStore;
import com.joako601.repopulse.github.domain.Installation;
import com.joako601.repopulse.github.domain.Issue;
import com.joako601.repopulse.github.domain.IssueState;
import com.joako601.repopulse.github.domain.Repository;
import com.joako601.repopulse.support.GitHubPayloads;
import com.joako601.repopulse.support.GraphQlHistory;
import com.joako601.repopulse.support.IntegrationTest;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;

class HistorySyncIntegrationTest extends IntegrationTest {

    @Autowired
    HistorySyncService historySync;

    @Autowired
    HistorySyncStore syncStore;

    @Autowired
    CatalogStore catalog;

    @Autowired
    IssueCatalog issueCatalog;

    @BeforeEach
    void installApp() {
        catalog.saveInstallation(Installation.idOnly(INSTALLATION_ID));
        addRepository(REPOSITORY_ID, GitHubPayloads.REPO);
        // Both kinds are imported; each test replaces what it is about.
        stubPage(null, okJson(GraphQlHistory.page(null)));
        stubIssues(null, okJson(GraphQlHistory.issuePage(null)));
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
        GITHUB.verify(2, requestsFor(PULL_REQUESTS));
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
        assertThat(jdbc.sql("select attempts || ' ' || cursor from github_history_sync where kind = 'PULL_REQUESTS'").query(String.class).single())
                .isEqualTo("1 PAGE-2");

        stubPage("PAGE-2", okJson(GraphQlHistory.page(null, GraphQlHistory.openPr(1, daysAgo(5), daysAgo(4)))));
        makeDue();
        drain();

        assertThat(storedNumbers()).isEqualTo("1,2");
        assertThat(isComplete()).isTrue();
        GITHUB.verify(1, requestsFor(PULL_REQUESTS)
                .withRequestBody(matchingJsonPath("$.variables.cursor", absent())));
    }

    @Test
    void rateLimitPausesTheWholeInstallationWithoutCountingAsFailure() {
        addRepository(2002, "other-repo");
        Instant reset = Instant.now().plus(30, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.SECONDS);
        var rateLimited = okJson(GraphQlHistory.error("RATE_LIMITED", "API rate limit exceeded"))
                .withHeader("X-RateLimit-Remaining", "0")
                .withHeader("X-RateLimit-Reset", String.valueOf(reset.getEpochSecond()));
        stubPage(null, rateLimited);
        stubIssues(null, rateLimited);

        historySync.enqueueNewRepositories();
        drain();

        GITHUB.verify(1, postRequestedFor(urlEqualTo("/graphql")));
        assertThat(jdbc.sql("select count(*) from github_history_sync where next_run_at = to_timestamp(:reset)"
                        + " and attempts = 0 and locked_until is null")
                .param("reset", reset.getEpochSecond()).query(Integer.class).single())
                .as("both kinds of both repositories").isEqualTo(4);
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
        GITHUB.verify(1, requestsFor(PULL_REQUESTS));
    }

    @Test
    void anImportIsClaimedByOneWorkerUntilItsLeaseExpires() {
        historySync.enqueueNewRepositories();
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);

        var first = syncStore.claimNext(now, now.plusSeconds(60)).orElseThrow();
        var other = syncStore.claimNext(now, now.plusSeconds(90)).orElseThrow();
        assertThat(List.of(first.kind(), other.kind())).containsExactly(PULL_REQUESTS, ISSUES);
        assertThat(syncStore.claimNext(now.plusSeconds(1), now.plusSeconds(61))).isEmpty();
        var second = syncStore.claimNext(now.plusSeconds(61), now.plusSeconds(121)).orElseThrow();
        assertThat(second.kind()).isEqualTo(PULL_REQUESTS);

        // The first worker lost its claim: it can no longer save progress.
        assertThat(syncStore.advance(first, "STALE", now)).isFalse();
        assertThat(syncStore.advance(second, "PAGE-2", now)).isTrue();
    }

    /**
     * PostgreSQL chose a plan that claimed both when its statistics were from when there was one import,
     * and the first one due was also stored first.
     */
    @Test
    void claimsOneImportAtATimeWhenTheStatisticsAreOutdated() {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        Instant leaseUntil = now.plusSeconds(60);
        syncStore.enqueueNewRepositories(now, now);
        jdbc.sql("delete from github_history_sync where kind = 'ISSUES'").update();
        jdbc.sql("analyze github_history_sync").update();
        assertThat(syncStore.enqueueNewRepositories(now, now)).as("only the missing one").isOne();

        var first = syncStore.claimNext(now, leaseUntil).orElseThrow();
        assertThat(first.kind()).isEqualTo(PULL_REQUESTS);
        assertThat(claimedKinds()).containsExactly("PULL_REQUESTS");

        var second = syncStore.claimNext(now, leaseUntil).orElseThrow();
        assertThat(second.kind()).isEqualTo(ISSUES);
        assertThat(claimedKinds()).containsExactlyInAnyOrder("PULL_REQUESTS", "ISSUES");
        assertThat(syncStore.claimNext(now, leaseUntil)).isEmpty();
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

    @Test
    void importsIssuesUntilTheStartOfTheWindow() {
        String responded = daysAgo(8);
        stubIssues(null, okJson(GraphQlHistory.issuePage("PAGE-2",
                GraphQlHistory.openIssue(3, daysAgo(400), daysAgo(1)).closed("NOT_PLANNED", daysAgo(1)),
                GraphQlHistory.openIssue(2, daysAgo(10), daysAgo(8))
                        .withComments(GraphQlHistory.comment(GraphQlHistory.actor("User", "hubot"), responded)))));
        stubIssues("PAGE-2", okJson(GraphQlHistory.issuePage("PAGE-3",
                GraphQlHistory.openIssue(1, daysAgo(300), daysAgo(200)),
                GraphQlHistory.openIssue(4, daysAgo(500), daysAgo(499)))));

        historySync.enqueueNewRepositories();
        assertThat(issueCatalog.importStatus(REPOSITORY_ID)).isEqualTo(ImportStatus.IMPORTING);
        drain();

        // #4 is outside the window, so it is not stored and page 3 is never requested.
        assertThat(jdbc.sql("select string_agg(number || ' ' || state || ' ' || coalesce(state_reason, '-'), ',' order by number)"
                + " from github_issue").query(String.class).single())
                .isEqualTo("1 OPEN -,2 OPEN -,3 CLOSED not_planned");
        assertThat(issueCatalog.findOpenIssues(REPOSITORY_ID)).extracting(IssueCatalog.CatalogIssue::firstResponseAt)
                .containsExactly(null, Instant.parse(responded));
        assertThat(issueCatalog.importStatus(REPOSITORY_ID)).isEqualTo(ImportStatus.COMPLETE);
        GITHUB.verify(2, requestsFor(ISSUES));
        assertThat(historySync.syncNextPage()).as("nothing due until the next resync").isFalse();
    }

    @Test
    void resyncOfIssuesReadsOnlyWhatChanged() {
        stubIssues(null, okJson(GraphQlHistory.issuePage(null, GraphQlHistory.openIssue(1, daysAgo(5), daysAgo(4)))));
        historySync.enqueueNewRepositories();
        drain();
        GITHUB.resetRequests();

        String justNow = Instant.now().truncatedTo(ChronoUnit.SECONDS).toString();
        stubIssues(null, okJson(GraphQlHistory.issuePage("PAGE-2",
                GraphQlHistory.openIssue(2, justNow, justNow), GraphQlHistory.openIssue(1, daysAgo(5), daysAgo(4)))));
        makeDue();
        drain();

        assertThat(storedIssues()).isEqualTo("1,2");
        assertThat(isComplete(ISSUES)).isTrue();
        GITHUB.verify(1, requestsFor(ISSUES));
    }

    @Test
    void repositoriesImportedBeforeOnlyGetTheMissingImport() {
        historySync.enqueueNewRepositories();
        drain();
        jdbc.sql("delete from github_history_sync where kind = 'ISSUES'").update();
        String before = importRow(PULL_REQUESTS);
        GITHUB.resetRequests();

        assertThat(issueCatalog.importStatus(REPOSITORY_ID)).isEqualTo(ImportStatus.IMPORTING);
        historySync.enqueueNewRepositories();
        historySync.enqueueNewRepositories();
        drain();

        assertThat(importRow(PULL_REQUESTS)).isEqualTo(before);
        assertThat(isComplete(ISSUES)).isTrue();
        GITHUB.verify(1, requestsFor(ISSUES));
        GITHUB.verify(0, requestsFor(PULL_REQUESTS));
    }

    @Test
    void pullRequestsGoFirstWhenBothAreDue() {
        historySync.enqueueNewRepositories();

        assertThat(historySync.syncNextPage()).isTrue();
        assertThat(isComplete(PULL_REQUESTS)).isTrue();
        assertThat(isComplete(ISSUES)).isFalse();

        assertThat(historySync.syncNextPage()).isTrue();
        assertThat(isComplete(ISSUES)).isTrue();
    }

    @ParameterizedTest
    @EnumSource(HistoryKind.class)
    void aFailureOfOneKindDoesNotStopTheOther(HistoryKind failing) {
        HistoryKind other = failing == ISSUES ? PULL_REQUESTS : ISSUES;
        stubPage(null, okJson(GraphQlHistory.page("PAGE-2", GraphQlHistory.openPr(2, daysAgo(3), daysAgo(2)))));
        stubPage("PAGE-2", okJson(GraphQlHistory.page(null, GraphQlHistory.openPr(1, daysAgo(5), daysAgo(4)))));
        stubIssues(null, okJson(GraphQlHistory.issuePage("PAGE-2", GraphQlHistory.openIssue(2, daysAgo(3), daysAgo(2)))));
        stubIssues("PAGE-2", okJson(GraphQlHistory.issuePage(null, GraphQlHistory.openIssue(1, daysAgo(5), daysAgo(4)))));
        stubPage(failing, "PAGE-2", serverError());

        historySync.enqueueNewRepositories();
        drain();

        assertThat(isComplete(failing)).isFalse();
        assertThat(isComplete(other)).isTrue();
        assertThat(progress(failing)).isEqualTo("1 PAGE-2");
        assertThat(progress(other)).isEqualTo("0 -");
        assertThat(failing == ISSUES ? storedIssues() : storedNumbers()).isEqualTo("2");
        assertThat(failing == ISSUES ? storedNumbers() : storedIssues()).isEqualTo("1,2");
    }

    @Test
    void savingTheProgressOfOneKindLeavesTheOtherAlone() {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        Instant later = now.plusSeconds(3600);
        assertOnlyChangesItsOwnImport(task -> syncStore.advance(task, "PAGE-2", now));
        assertOnlyChangesItsOwnImport(task -> syncStore.complete(task, now, now, later));
        assertOnlyChangesItsOwnImport(task -> syncStore.fail(task, later, true, "failed"));
    }

    @Test
    void aRateLimitKeepsTheClaimOfTheOtherKind() {
        var tasks = claimBothWithTheSameLease();

        syncStore.postpone(tasks.getLast(), Instant.now().plusSeconds(600));

        assertThat(jdbc.sql("select kind from github_history_sync where locked_until is not null")
                .query(String.class).list()).containsExactly("PULL_REQUESTS");
        assertThat(syncStore.advance(tasks.getFirst(), "PAGE-2", Instant.now())).as("still its own").isTrue();
    }

    @Test
    void savingAPageKeepsThePauseSetWhileItWasFetched() {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        Instant reset = now.plusSeconds(1800);
        var tasks = claimBothWithTheSameLease();
        syncStore.postpone(tasks.getLast(), reset);

        assertThat(syncStore.advance(tasks.getFirst(), "PAGE-2", now)).isTrue();

        assertThat(progress(PULL_REQUESTS)).isEqualTo("0 PAGE-2");
        assertPausedAndReleased(PULL_REQUESTS, reset);
    }

    @Test
    void aFailureKeepsThePauseSetWhileThePageWasFetched() {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        Instant reset = now.plusSeconds(1800);
        var tasks = claimBothWithTheSameLease();
        syncStore.postpone(tasks.getLast(), reset);

        syncStore.fail(tasks.getFirst(), now.plusSeconds(60), false, "failed");

        assertThat(progress(PULL_REQUESTS)).isEqualTo("1 -");
        assertPausedAndReleased(PULL_REQUESTS, reset);
    }

    @Test
    void aFailureWaitsLongerThanThePauseIfItsBackoffDoes() {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        var tasks = claimBothWithTheSameLease();
        syncStore.postpone(tasks.getLast(), now.plusSeconds(60));

        syncStore.fail(tasks.getFirst(), now.plusSeconds(1800), false, "failed");

        assertPausedAndReleased(PULL_REQUESTS, now.plusSeconds(1800));
    }

    @Test
    void anImportedIssueDoesNotReplaceNewerDataButAddsItsFirstResponse() {
        Instant opened = Instant.parse(daysAgo(10));
        // As a webhook leaves it when the issue was commented before the App was installed.
        catalog.saveIssueIfNewer(new Issue(5001, REPOSITORY_ID, 1, "octocat", false, IssueState.CLOSED, "completed",
                opened, Instant.parse(daysAgo(1)), null, Instant.parse(daysAgo(1))));
        String responded = daysAgo(9);
        stubIssues(null, okJson(GraphQlHistory.issuePage(null, GraphQlHistory.openIssue(1, daysAgo(10), daysAgo(2))
                .withComments(GraphQlHistory.comment(GraphQlHistory.actor("User", "hubot"), responded)))));

        historySync.enqueueNewRepositories();
        drain();

        assertThat(jdbc.sql("select state || ' ' || state_reason from github_issue").query(String.class).single())
                .isEqualTo("CLOSED completed");
        assertThat(issueCatalog.findIssuesOpenedIn(REPOSITORY_ID, opened, opened.plusSeconds(1))).singleElement()
                .satisfies(issue -> assertThat(issue.firstResponseAt()).isEqualTo(Instant.parse(responded)));
    }

    @Test
    void anImportedIssueKeepsAnEarlierFirstResponse() {
        Instant opened = Instant.parse(daysAgo(10));
        Instant responded = Instant.parse(daysAgo(9));
        catalog.saveIssueIfNewer(new Issue(5001, REPOSITORY_ID, 1, "octocat", false, IssueState.OPEN, null, opened,
                null, null, opened));
        catalog.recordIssueResponse(5001, responded);
        // That comment was deleted since: GitHub only returns a later one.
        stubIssues(null, okJson(GraphQlHistory.issuePage(null, GraphQlHistory.openIssue(1, daysAgo(10), daysAgo(2))
                .withComments(GraphQlHistory.comment(GraphQlHistory.actor("User", "hubot"), daysAgo(2))))));

        historySync.enqueueNewRepositories();
        drain();

        assertThat(issueCatalog.findOpenIssues(REPOSITORY_ID)).singleElement()
                .satisfies(issue -> assertThat(issue.firstResponseAt()).isEqualTo(responded));
    }

    @Test
    void anImportedIssueThatWasDeletedIsNotBroughtBack() {
        Instant opened = Instant.parse(daysAgo(10));
        catalog.saveIssueIfNewer(new Issue(5001, REPOSITORY_ID, 1, "octocat", false, IssueState.OPEN, null, opened,
                null, null, opened));
        catalog.markIssueDeleted(5001, Instant.parse(daysAgo(3)));
        stubIssues(null, okJson(GraphQlHistory.issuePage(null, GraphQlHistory.openIssue(1, daysAgo(10), daysAgo(2))
                .withComments(GraphQlHistory.comment(GraphQlHistory.actor("User", "hubot"), daysAgo(2))))));

        historySync.enqueueNewRepositories();
        drain();

        assertThat(isComplete(ISSUES)).isTrue();
        assertThat(issueCatalog.findOpenIssues(REPOSITORY_ID)).isEmpty();
        assertThat(issueCatalog.findIssuesOpenedIn(REPOSITORY_ID, opened, opened.plusSeconds(1))).isEmpty();
    }

    /** Both ways, with leases that end at the same time: the lease alone does not tell the imports apart. */
    private void assertOnlyChangesItsOwnImport(Consumer<HistorySyncStore.Task> save) {
        for (HistoryKind kind : HistoryKind.values()) {
            HistoryKind other = kind == ISSUES ? PULL_REQUESTS : ISSUES;
            var task = claimBothWithTheSameLease().stream().filter(t -> t.kind() == kind).findFirst().orElseThrow();
            String before = importRow(kind);
            String otherBefore = importRow(other);

            save.accept(task);

            assertThat(importRow(kind)).isNotEqualTo(before);
            assertThat(importRow(other)).isEqualTo(otherBefore);
        }
    }

    private List<HistorySyncStore.Task> claimBothWithTheSameLease() {
        jdbc.sql("delete from github_history_sync").update();
        historySync.enqueueNewRepositories();
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        Instant leaseUntil = now.plusSeconds(60);
        return List.of(syncStore.claimNext(now, leaseUntil).orElseThrow(), syncStore.claimNext(now, leaseUntil).orElseThrow());
    }

    /** Not due before that moment, and nobody holds its claim. */
    private void assertPausedAndReleased(HistoryKind kind, Instant until) {
        assertThat(jdbc.sql("select next_run_at from github_history_sync where kind = :kind and locked_until is null")
                .param("kind", kind.name()).query(OffsetDateTime.class).optional())
                .hasValueSatisfying(nextRunAt -> assertThat(nextRunAt.toInstant()).isEqualTo(until));
    }

    private List<String> claimedKinds() {
        return jdbc.sql("select kind from github_history_sync where locked_until is not null")
                .query(String.class).list();
    }

    /** Every column. */
    private String importRow(HistoryKind kind) {
        return jdbc.sql("select h::text from github_history_sync h where kind = :kind")
                .param("kind", kind.name()).query(String.class).single();
    }

    private String progress(HistoryKind kind) {
        return jdbc.sql("select attempts || ' ' || coalesce(cursor, '-') from github_history_sync where kind = :kind")
                .param("kind", kind.name()).query(String.class).single();
    }

    private String storedIssues() {
        return jdbc.sql("select string_agg(number::text, ',' order by number) from github_issue")
                .query(String.class).single();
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
        return isComplete(PULL_REQUESTS);
    }

    private boolean isComplete(HistoryKind kind) {
        return jdbc.sql("select completed_at is not null from github_history_sync where kind = :kind")
                .param("kind", kind.name()).query(Boolean.class).single();
    }

    private String storedNumbers() {
        return jdbc.sql("select string_agg(number::text, ',' order by number) from github_pull_request")
                .query(String.class).single();
    }

    private static String daysAgo(int days) {
        return Instant.now().minus(days, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS).toString();
    }

    private static void stubPage(String cursor, ResponseDefinitionBuilder response) {
        stubPage(PULL_REQUESTS, cursor, response);
    }

    private static void stubIssues(String cursor, ResponseDefinitionBuilder response) {
        stubPage(ISSUES, cursor, response);
    }

    private static void stubPage(HistoryKind kind, String cursor, ResponseDefinitionBuilder response) {
        GITHUB.stubFor(post(urlEqualTo("/graphql"))
                .withRequestBody(matchingJsonPath("$.query", containing(queryName(kind))))
                .withRequestBody(matchingJsonPath("$.variables.cursor", cursor == null ? absent() : equalTo(cursor)))
                .willReturn(response));
    }

    private static RequestPatternBuilder requestsFor(HistoryKind kind) {
        return postRequestedFor(urlEqualTo("/graphql"))
                .withRequestBody(matchingJsonPath("$.query", containing(queryName(kind))));
    }

    private static String queryName(HistoryKind kind) {
        return switch (kind) {
            case PULL_REQUESTS -> "query pullRequestHistory(";
            case ISSUES -> "query issueHistory(";
        };
    }
}
