package com.joako601.repopulse.github;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.joako601.repopulse.github.application.CatalogStore;
import com.joako601.repopulse.github.application.RepositoryAccessService;
import com.joako601.repopulse.github.domain.PullRequestState;
import com.joako601.repopulse.github.domain.Repository;
import com.joako601.repopulse.support.GitHubPayloads;
import com.joako601.repopulse.support.GitHubStubs;
import com.joako601.repopulse.support.IntegrationTest;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;

class CatalogSyncIntegrationTest extends IntegrationTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(10);

    @Autowired
    RepositoryAccessService access;

    @Autowired
    CatalogStore catalog;

    @Autowired
    IssueCatalog issues;

    @Test
    void storesInstallationRepositoryAndPullRequestFromPullRequestEvent() {
        postWebhook("pull_request", UUID.randomUUID().toString(),
                GitHubPayloads.pullRequest("closed", GitHubPayloads.pr().merged("2026-12-02T09:00:00Z")));

        await().atMost(TIMEOUT).until(() -> catalog.findPullRequest(GitHubPayloads.REPOSITORY_ID, 7).isPresent());

        assertThat(catalog.findInstallation(GitHubPayloads.INSTALLATION_ID)).isPresent();
        assertThat(catalog.findRepository(GitHubPayloads.REPOSITORY_ID)).hasValueSatisfying(repo -> {
            assertThat(repo.fullName()).isEqualTo("octo-org/hello-world");
            assertThat(repo.installationId()).isEqualTo(GitHubPayloads.INSTALLATION_ID);
            assertThat(repo.isPrivate()).isTrue();
            assertThat(repo.defaultBranch()).isEqualTo("main");
        });
        assertThat(catalog.findPullRequest(GitHubPayloads.REPOSITORY_ID, 7)).hasValueSatisfying(pr -> {
            assertThat(pr.state()).isEqualTo(PullRequestState.MERGED);
            assertThat(pr.title()).isEqualTo("feat(api): add pull request labels");
            assertThat(pr.additions()).isEqualTo(20);
            assertThat(pr.authorLogin()).isEqualTo("octocat");
            assertThat(pr.timeToMerge()).contains(Duration.ofHours(23));
        });
    }

    @Test
    void staleEventDoesNotOverwriteNewerState() {
        var merged = GitHubPayloads.pr().merged("2026-12-02T09:00:00Z");
        var olderEdit = GitHubPayloads.pr().withTitle("feat: old title").withUpdatedAt("2026-12-01T11:00:00Z");

        String mergedDelivery = UUID.randomUUID().toString();
        String staleDelivery = UUID.randomUUID().toString();
        postWebhook("pull_request", mergedDelivery, GitHubPayloads.pullRequest("closed", merged));
        postWebhook("pull_request", staleDelivery, GitHubPayloads.pullRequest("edited", olderEdit));

        await().atMost(TIMEOUT).until(() -> "PROCESSED".equals(inboxStatus(staleDelivery))
                && pendingPublications() == 0);

        assertThat(catalog.findPullRequest(GitHubPayloads.REPOSITORY_ID, 7)).hasValueSatisfying(pr -> {
            assertThat(pr.state()).isEqualTo(PullRequestState.MERGED);
            assertThat(pr.title()).isEqualTo("feat(api): add pull request labels");
            assertThat(pr.gitHubUpdatedAt()).isEqualTo(Instant.parse("2026-12-02T09:00:00Z"));
        });
    }

    @Test
    void reviewIsStoredAndKeepsPullRequestSize() {
        deliver("pull_request", GitHubPayloads.pullRequest("opened", GitHubPayloads.pr()));
        // The pull request inside a review webhook has no line counts; they must not be erased.
        deliver("pull_request_review", GitHubPayloads.review("submitted",
                GitHubPayloads.pr().withUpdatedAt("2026-12-01T11:00:00Z"), 900, "hubot", "User", "approved",
                "2026-12-01T11:00:00Z"));

        assertThat(catalog.findPullRequest(GitHubPayloads.REPOSITORY_ID, 7)).hasValueSatisfying(pr -> {
            assertThat(pr.additions()).isEqualTo(20);
            assertThat(pr.deletions()).isEqualTo(5);
            assertThat(pr.changedFiles()).isEqualTo(3);
            assertThat(pr.gitHubUpdatedAt()).isEqualTo(Instant.parse("2026-12-01T11:00:00Z"));
        });
        assertThat(jdbc.sql("select reviewer_login || ' ' || state from github_pull_request_review where id = 900")
                .query(String.class).single()).isEqualTo("hubot APPROVED");
    }

    @Test
    void dismissedReviewStaysDismissedWhenAnOlderEventArrivesLate() {
        var pr = GitHubPayloads.pr();
        deliver("pull_request_review", GitHubPayloads.review("dismissed", pr, 900, "hubot", "User", "dismissed",
                "2026-12-01T11:00:00Z"));
        deliver("pull_request_review", GitHubPayloads.review("submitted", pr, 900, "hubot", "User", "approved",
                "2026-12-01T11:00:00Z"));

        assertThat(jdbc.sql("select state from github_pull_request_review where id = 900")
                .query(String.class).single()).isEqualTo("DISMISSED");
    }

    @Test
    void keepsTheFirstTimeThePullRequestWasReadyForReview() {
        deliver("pull_request", GitHubPayloads.pullRequest("ready_for_review",
                GitHubPayloads.pr().withUpdatedAt("2026-12-01T12:00:00Z")));
        deliver("pull_request", GitHubPayloads.pullRequest("ready_for_review",
                GitHubPayloads.pr().withUpdatedAt("2026-12-03T12:00:00Z")));

        assertThat(jdbc.sql("select ready_for_review_at = '2026-12-01T12:00:00Z' from github_pull_request")
                .query(Boolean.class).single()).isTrue();
    }

    @Test
    void tracksInstallationLifecycle() {
        postWebhook("installation", UUID.randomUUID().toString(), GitHubPayloads.installation("created"));

        await().atMost(TIMEOUT).until(() -> catalog.findRepository(GitHubPayloads.REPOSITORY_ID).isPresent());
        assertThat(catalog.findInstallation(GitHubPayloads.INSTALLATION_ID)).hasValueSatisfying(installation -> {
            assertThat(installation.accountLogin()).isEqualTo("octo-org");
            assertThat(installation.accountType()).isEqualTo("Organization");
        });
        assertThat(repositoryActive()).isTrue();

        postWebhook("installation", UUID.randomUUID().toString(), GitHubPayloads.installation("deleted"));

        await().atMost(TIMEOUT).until(() -> !repositoryActive());
        assertThat(jdbc.sql("select deleted_at is not null from github_installation where id = :id")
                .param("id", GitHubPayloads.INSTALLATION_ID).query(Boolean.class).single()).isTrue();
    }

    @Test
    void stopsFollowingRepositoriesThatGitHubDoesNotReportAsRemoved() {
        deliver("installation", GitHubPayloads.installation("created"));
        catalog.saveRepository(new Repository(2002, GitHubPayloads.INSTALLATION_ID, "octo-org", "other", false, "main"));
        jdbc.sql("""
                insert into github_history_sync (repository_id, kind, data_since, since, pass_started_at, next_run_at)
                values (1001, 'PULL_REQUESTS', now(), now(), now(), now()),
                    (2002, 'PULL_REQUESTS', now(), now(), now(), now()), (2002, 'ISSUES', now(), now(), now(), now())
                """).update();

        deliver("installation_repositories", GitHubPayloads.limitedToThisRepository());

        assertThat(catalog.findActiveRepositories(GitHubPayloads.INSTALLATION_ID)).containsExactly(GitHubPayloads.REPOSITORY_ID);
        assertThat(jdbc.sql("select repository_id from github_history_sync").query(Long.class).list())
                .containsExactly(GitHubPayloads.REPOSITORY_ID);
    }

    @Test
    void dailyCheckRecoversALostWebhookButNotWhenGitHubFails() {
        deliver("installation", GitHubPayloads.installation("created"));
        GITHUB.stubFor(get(urlPathEqualTo("/installation/repositories")).willReturn(aResponse().withStatus(500)));
        access.removeInaccessible();
        assertThat(repositoryActive()).isTrue();

        GitHubStubs.accessibleRepositories(GITHUB);
        access.removeInaccessible();
        assertThat(repositoryActive()).isFalse();
    }

    @Test
    void storesIssuesWithoutTheirTextAndTheirFirstResponse() {
        deliver("issues", GitHubPayloads.issue("opened", "open", "2026-12-01T10:00:00Z"));
        deliver("issue_comment", GitHubPayloads.issueComment("created", 1, "octocat", "User", "2026-12-01T11:00:00Z"));
        deliver("issue_comment", GitHubPayloads.issueComment("created", 2, "renovate[bot]", "Bot", "2026-12-01T12:00:00Z"));
        deliver("issue_comment", GitHubPayloads.pullRequestComment());
        assertThat(firstResponse()).as("the author and bots do not respond").isNull();

        deliver("issue_comment", GitHubPayloads.issueComment("created", 3, "hubot", "User", "2026-12-02T10:00:00Z"));
        deliver("issue_comment", GitHubPayloads.issueComment("created", 4, "monalisa", "User", "2026-12-02T09:00:00Z"));
        deliver("issue_comment", GitHubPayloads.issueComment("edited", 5, "monalisa", "User", "2026-12-01T13:00:00Z"));
        assertThat(firstResponse()).isEqualTo("2026-12-02T09:00:00Z");

        deliver("issues", GitHubPayloads.issue("closed", "closed", "2026-12-03T10:00:00Z"));
        deliver("issues", GitHubPayloads.issue("edited", "open", "2026-12-01T10:30:00Z")); // older, arrives late
        assertThat(jdbc.sql("select state || ' ' || state_reason from github_issue").query(String.class).single())
                .isEqualTo("CLOSED completed");
        assertThat(firstResponse()).as("kept by a newer issue update").isEqualTo("2026-12-02T09:00:00Z");
        assertThat(jdbc.sql("select t::text from github_issue t").query(String.class).single())
                .doesNotContain("must not be stored");

        assertThat(issuesInCatalog()).containsExactly(3);
        deliver("issues", GitHubPayloads.issue("transferred", "open", "2026-12-04T10:00:00Z"));
        assertThat(issuesInCatalog()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = { "deleted", "transferred" })
    void lateEventsDoNotBringBackAnIssueThatIsGone(String action) {
        deliver("issues", GitHubPayloads.issue("opened", "open", "2026-12-01T10:00:00Z"));
        assertThat(issuesInCatalog()).containsExactly(3);

        deliver("issues", GitHubPayloads.issue(action, "open", "2026-12-03T10:00:00Z"));
        assertThat(issuesInCatalog()).isEmpty();
        assertThat(issueMarkedDeleted()).isTrue();

        deliver("issues", GitHubPayloads.issue("edited", "open", "2026-12-02T10:00:00Z"));
        deliver("issue_comment", GitHubPayloads.issueComment("created", 1, "hubot", "User", "2026-12-02T11:00:00Z"));
        // Not even with a newer time: the mark rejects them, not only the date.
        deliver("issues", GitHubPayloads.issue("edited", "open", "2026-12-04T10:00:00Z"));
        deliver("issue_comment", GitHubPayloads.issueComment("created", 2, "hubot", "User", "2026-12-04T11:00:00Z"));
        assertThat(issuesInCatalog()).isEmpty();
        assertThat(issueMarkedDeleted()).isTrue();
    }

    @Test
    void issueFirstKnownByItsDeletionIsNotBroughtBackByALateOpened() {
        deliver("issues", GitHubPayloads.issue("deleted", "open", "2026-12-03T10:00:00Z"));
        assertThat(issueMarkedDeleted()).isTrue();

        deliver("issues", GitHubPayloads.issue("opened", "open", "2026-12-01T10:00:00Z"));
        assertThat(issuesInCatalog()).isEmpty();
        assertThat(issueMarkedDeleted()).isTrue();
    }

    @Test
    void commentWithTheSameTimeDoesNotReopenAClosedIssue() {
        deliver("issues", GitHubPayloads.issue("closed", "closed", "2026-12-03T10:00:00Z"));
        deliver("issue_comment", GitHubPayloads.issueComment("created", 1, "hubot", "User", "2026-12-03T10:00:00Z"));

        assertClosedAndRespondedAt("2026-12-03T10:00:00Z");
    }

    @Test
    void closingWithTheSameTimeAsAnEarlierCommentClosesTheIssue() {
        deliver("issue_comment", GitHubPayloads.issueComment("created", 1, "hubot", "User", "2026-12-03T10:00:00Z"));
        deliver("issues", GitHubPayloads.issue("closed", "closed", "2026-12-03T10:00:00Z"));

        assertClosedAndRespondedAt("2026-12-03T10:00:00Z");
    }

    @Test
    void commentArrivingBeforeItsIssueStoresBoth() {
        deliver("issue_comment", GitHubPayloads.issueComment("created", 1, "hubot", "User", "2026-12-02T10:00:00Z"));
        assertThat(jdbc.sql("select number || ' ' || author_login || ' ' || state from github_issue")
                .query(String.class).single()).isEqualTo("3 octocat OPEN");
        assertThat(firstResponse()).isEqualTo("2026-12-02T10:00:00Z");

        deliver("issues", GitHubPayloads.issue("opened", "open", "2026-12-01T10:00:00Z")); // arrives late
        assertThat(issueCount()).isEqualTo(1);
        assertThat(firstResponse()).isEqualTo("2026-12-02T10:00:00Z");
    }

    @Test
    void ignoresCommentsOnPullRequests() {
        String delivery = UUID.randomUUID().toString();
        postWebhook("issue_comment", delivery, GitHubPayloads.pullRequestComment());

        await().atMost(TIMEOUT).until(() -> "IGNORED".equals(inboxStatus(delivery)));
        assertThat(issueCount()).isZero();
    }

    private void assertClosedAndRespondedAt(String time) {
        assertThat(jdbc.sql("select state || ' ' || state_reason from github_issue").query(String.class).single())
                .isEqualTo("CLOSED completed");
        assertThat(issues.findOpenIssues(GitHubPayloads.REPOSITORY_ID)).isEmpty();
        assertThat(issues.findIssuesOpenedIn(GitHubPayloads.REPOSITORY_ID, Instant.EPOCH, Instant.parse("2027-01-01T00:00:00Z")))
                .singleElement().satisfies(issue -> {
                    assertThat(issue.closedAt()).isEqualTo(Instant.parse(time));
                    assertThat(issue.firstResponseAt()).isEqualTo(Instant.parse(time));
                });
    }

    /** Numbers of the issues that either query of the catalog returns. */
    private Set<Integer> issuesInCatalog() {
        return Stream.concat(
                issues.findOpenIssues(GitHubPayloads.REPOSITORY_ID).stream(),
                issues.findIssuesOpenedIn(GitHubPayloads.REPOSITORY_ID, Instant.EPOCH, Instant.parse("2027-01-01T00:00:00Z"))
                        .stream()).map(IssueCatalog.CatalogIssue::number).collect(Collectors.toSet());
    }

    private boolean issueMarkedDeleted() {
        return jdbc.sql("select deleted_at is not null from github_issue").query(Boolean.class).single();
    }

    private int issueCount() {
        return jdbc.sql("select count(*) from github_issue").query(Integer.class).single();
    }

    private String firstResponse() {
        return jdbc.sql("select to_char(first_response_at at time zone 'UTC', 'YYYY-MM-DD\"T\"HH24:MI:SS\"Z\"') from github_issue")
                .query(String.class).list().getFirst();
    }

    private void deliver(String eventType, String payload) {
        String delivery = UUID.randomUUID().toString();
        postWebhook(eventType, delivery, payload);
        // Ignored deliveries (like comments on pull requests) are finished too.
        await().atMost(TIMEOUT).until(() -> List.of("PROCESSED", "IGNORED").contains(inboxStatus(delivery))
                && pendingPublications() == 0);
    }

    private boolean repositoryActive() {
        return jdbc.sql("select active from github_repository where id = :id")
                .param("id", GitHubPayloads.REPOSITORY_ID).query(Boolean.class).single();
    }

    private int pendingPublications() {
        return jdbc.sql("select count(*) from event_publication where completion_date is null")
                .query(Integer.class).single();
    }
}
