package com.joako601.repopulse.ingestion.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.joako601.repopulse.ingestion.domain.InboxEvent;
import com.joako601.repopulse.ingestion.events.InstallationWebhookReceived;
import com.joako601.repopulse.ingestion.events.IssueCommentWebhookReceived;
import com.joako601.repopulse.ingestion.events.IssueWebhookReceived;
import com.joako601.repopulse.ingestion.events.PullRequestInfo;
import com.joako601.repopulse.ingestion.events.PullRequestReviewWebhookReceived;
import com.joako601.repopulse.ingestion.events.PullRequestWebhookReceived;
import com.joako601.repopulse.support.GitHubPayloads;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class WebhookEventTranslatorTest {

    private final WebhookEventTranslator translator = new WebhookEventTranslator(JsonMapper.builder().build());

    @Test
    void translatesPullRequestEvent() {
        var pr = GitHubPayloads.pr().withLabels("bug", "size/S");

        var event = translator.translate(inbox("pull_request", GitHubPayloads.pullRequest("synchronize", pr)));

        assertThat(event).get().isInstanceOfSatisfying(PullRequestWebhookReceived.class, e -> {
            assertThat(e.deliveryId()).isEqualTo("delivery-1");
            assertThat(e.action()).isEqualTo("synchronize");
            assertThat(e.installationId()).isEqualTo(GitHubPayloads.INSTALLATION_ID);
            assertThat(e.repositoryRef().fullName()).isEqualTo("octo-org/hello-world");
            assertThat(e.repository().isPrivate()).isTrue();
            assertThat(e.pullRequest().number()).isEqualTo(7);
            assertThat(e.pullRequest().title()).isEqualTo("feat(api): add pull request labels");
            assertThat(e.pullRequest().additions()).isEqualTo(20);
            assertThat(e.pullRequest().deletions()).isEqualTo(5);
            assertThat(e.pullRequest().labels()).containsExactly("bug", "size/S");
            assertThat(e.pullRequest().merged()).isFalse();
            assertThat(e.pullRequest().createdAt()).isEqualTo(Instant.parse("2026-12-01T10:00:00Z"));
            assertThat(e.pullRequest().mergedAt()).isNull();
            assertThat(e.pullRequest().mergeCommitSha()).as("test merge of an open pull request").isNull();
            assertThat(e.pullRequest().breakingChange()).isFalse();
        });
    }

    @Test
    void detectsMergedPullRequest() {
        var pr = GitHubPayloads.pr().merged("2026-12-02T09:00:00Z");

        var event = translator.translate(inbox("pull_request", GitHubPayloads.pullRequest("closed", pr)));

        assertThat(event).get().isInstanceOfSatisfying(PullRequestWebhookReceived.class, e -> {
            assertThat(e.pullRequest().merged()).isTrue();
            assertThat(e.pullRequest().mergedAt()).isEqualTo(Instant.parse("2026-12-02T09:00:00Z"));
            assertThat(e.pullRequest().mergeCommitSha()).isEqualTo("c".repeat(40));
        });
    }

    @Test
    void detectsBreakingChangeInTheBodyWithoutKeepingIt() {
        var pr = GitHubPayloads.pr().withBody("BREAKING CHANGE: the old endpoint is gone");

        var event = translator.translate(inbox("pull_request", GitHubPayloads.pullRequest("edited", pr)));

        assertThat(event).get().isInstanceOfSatisfying(PullRequestWebhookReceived.class, e -> {
            assertThat(e.pullRequest().breakingChange()).isTrue();
            assertThat(e.toString()).doesNotContain("old endpoint");
        });
    }

    /** Events wait in the database to be retried, so an update must still read those of the previous version. */
    @Test
    void readsEventsStoredBeforeTheNewFieldsExisted() {
        var info = JsonMapper.builder().build().readValue("""
                {"id":1,"number":7,"title":"fix: x","state":"open","draft":false,"merged":false,
                 "createdAt":"2026-12-01T10:00:00Z","updatedAt":"2026-12-01T10:00:00Z"}""", PullRequestInfo.class);

        assertThat(info.breakingChange()).isFalse();
        assertThat(info.mergeCommitSha()).isNull();
    }

    @Test
    void translatesReviewEvent() {
        String payload = GitHubPayloads.review("submitted", GitHubPayloads.pr(), 900, "lint-bot[bot]", "Bot",
                "changes_requested", "2026-12-01T11:00:00Z");

        var event = translator.translate(inbox("pull_request_review", payload));

        assertThat(event).get().isInstanceOfSatisfying(PullRequestReviewWebhookReceived.class, e -> {
            assertThat(e.action()).isEqualTo("submitted");
            assertThat(e.pullRequest().number()).isEqualTo(7);
            assertThat(e.pullRequest().additions()).isNull();
            assertThat(e.review()).isEqualTo(new PullRequestReviewWebhookReceived.Review(900, "lint-bot[bot]", true,
                    "changes_requested", Instant.parse("2026-12-01T11:00:00Z")));
        });
    }

    @Test
    void translatesInstallationEvent() {
        var event = translator.translate(inbox("installation", GitHubPayloads.installation("created")));

        assertThat(event).get().isInstanceOfSatisfying(InstallationWebhookReceived.class, e -> {
            assertThat(e.action()).isEqualTo("created");
            assertThat(e.account().login()).isEqualTo("octo-org");
            assertThat(e.account().type()).isEqualTo("Organization");
            assertThat(e.repositoriesAdded()).singleElement().satisfies(repo -> {
                assertThat(repo.owner()).isEqualTo("octo-org");
                assertThat(repo.name()).isEqualTo("hello-world");
            });
        });
    }

    @Test
    void translatesInstallationRepositoriesEvent() {
        String payload = """
                {"action":"removed","installation":{"id":4242,"account":{"login":"octo-org","id":99,"type":"Organization"}},
                 "repositories_added":[],
                 "repositories_removed":[{"id":1001,"full_name":"octo-org/hello-world","private":true}]}
                """;

        var event = translator.translate(inbox("installation_repositories", payload));

        assertThat(event).get().isInstanceOfSatisfying(InstallationWebhookReceived.class, e -> {
            assertThat(e.repositoriesAdded()).isEmpty();
            assertThat(e.repositoriesRemoved()).extracting(InstallationWebhookReceived.RepositorySummary::id)
                    .containsExactly(1001L);
        });
    }

    @Test
    void translatesIssueEventWithoutItsText() {
        var event = translator.translate(inbox("issues", GitHubPayloads.issue("closed", "closed", "2026-12-03T10:00:00Z")));

        assertThat(event).get().isInstanceOfSatisfying(IssueWebhookReceived.class, e -> {
            assertThat(e.action()).isEqualTo("closed");
            assertThat(e.repository().id()).isEqualTo(GitHubPayloads.REPOSITORY_ID);
            assertThat(e.issue().number()).isEqualTo(3);
            assertThat(e.issue().authorLogin()).isEqualTo("octocat");
            assertThat(e.issue().authorIsBot()).isFalse();
            assertThat(e.issue().state()).isEqualTo("closed");
            assertThat(e.issue().stateReason()).isEqualTo("completed");
            assertThat(e.issue().createdAt()).isEqualTo(Instant.parse("2026-12-01T10:00:00Z"));
            assertThat(e.issue().closedAt()).isEqualTo(Instant.parse("2026-12-03T10:00:00Z"));
            assertThat(e.toString()).doesNotContain("must not be stored");
        });
    }

    @Test
    void translatesCommentsOnIssuesButNotOnPullRequests() {
        var event = translator.translate(inbox("issue_comment",
                GitHubPayloads.issueComment("created", 9, "dependabot[bot]", "Bot", "2026-12-02T10:00:00Z")));

        assertThat(event).get().isInstanceOfSatisfying(IssueCommentWebhookReceived.class, e -> {
            assertThat(e.issue().number()).isEqualTo(3);
            assertThat(e.comment().id()).isEqualTo(9);
            assertThat(e.comment().authorLogin()).isEqualTo("dependabot[bot]");
            assertThat(e.comment().authorIsBot()).isTrue();
            assertThat(e.comment().createdAt()).isEqualTo(Instant.parse("2026-12-02T10:00:00Z"));
            assertThat(e.toString()).doesNotContain("must not be stored");
        });
        assertThat(translator.translate(inbox("issue_comment", GitHubPayloads.pullRequestComment()))).isEmpty();
    }

    @Test
    void ignoresUnhandledEventTypes() {
        assertThat(translator.translate(inbox("ping", GitHubPayloads.ping()))).isEmpty();
        assertThat(translator.translate(inbox("push", "{}"))).isEmpty();
    }

    @Test
    void rejectsPullRequestWithoutRequiredFields() {
        String payload = """
                {"action":"opened","installation":{"id":1},"repository":{"id":1}}""";

        assertThatThrownBy(() -> translator.translate(inbox("pull_request", payload)))
                .isInstanceOf(InvalidWebhookPayloadException.class)
                .hasMessageContaining("pull_request");
    }

    private static InboxEvent inbox(String eventType, String payload) {
        return new InboxEvent(1L, "delivery-1", eventType, null, payload, 0);
    }
}
