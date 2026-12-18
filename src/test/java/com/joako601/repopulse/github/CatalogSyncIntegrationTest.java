package com.joako601.repopulse.github;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.joako601.repopulse.github.application.CatalogStore;
import com.joako601.repopulse.github.domain.PullRequestState;
import com.joako601.repopulse.support.GitHubPayloads;
import com.joako601.repopulse.support.IntegrationTest;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class CatalogSyncIntegrationTest extends IntegrationTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(10);

    @Autowired
    CatalogStore catalog;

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

    private void deliver(String eventType, String payload) {
        String delivery = UUID.randomUUID().toString();
        postWebhook(eventType, delivery, payload);
        await().atMost(TIMEOUT).until(() -> "PROCESSED".equals(inboxStatus(delivery)) && pendingPublications() == 0);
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
