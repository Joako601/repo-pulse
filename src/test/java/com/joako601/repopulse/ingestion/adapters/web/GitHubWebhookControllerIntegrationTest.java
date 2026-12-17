package com.joako601.repopulse.ingestion.adapters.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.joako601.repopulse.support.GitHubPayloads;
import com.joako601.repopulse.support.IntegrationTest;
import com.joako601.repopulse.support.WebhookSigner;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class GitHubWebhookControllerIntegrationTest extends IntegrationTest {

    @Test
    void storesSignedDeliveryAndReturns202() {
        String delivery = UUID.randomUUID().toString();
        String payload = GitHubPayloads.pullRequest("opened", GitHubPayloads.pr());

        assertThat(postWebhook("pull_request", delivery, payload)).hasStatus(HttpStatus.ACCEPTED);

        Map<String, Object> row = jdbc.sql("""
                        select event_type, action, installation_id, payload->'pull_request'->>'title' as title
                        from webhook_inbox where delivery_id = :id
                        """)
                .param("id", delivery)
                .query()
                .singleRow();
        assertThat(row)
                .containsEntry("event_type", "pull_request")
                .containsEntry("action", "opened")
                .containsEntry("installation_id", GitHubPayloads.INSTALLATION_ID)
                .containsEntry("title", "feat(api): add pull request labels");
    }

    @Test
    void duplicateDeliveryIsAcceptedButStoredOnce() {
        String delivery = UUID.randomUUID().toString();
        String payload = GitHubPayloads.pullRequest("opened", GitHubPayloads.pr());

        assertThat(postWebhook("pull_request", delivery, payload)).hasStatus(HttpStatus.ACCEPTED);
        assertThat(postWebhook("pull_request", delivery, payload)).hasStatus(HttpStatus.ACCEPTED);

        assertThat(inboxCount()).isEqualTo(1);
    }

    @Test
    void rejectsInvalidSignature() {
        String payload = GitHubPayloads.pullRequest("opened", GitHubPayloads.pr());
        String forged = WebhookSigner.sign("wrong-secret", payload.getBytes());

        assertThat(postWebhook("pull_request", UUID.randomUUID().toString(), payload, forged))
                .hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(inboxCount()).isZero();
    }

    @Test
    void rejectsMissingSignature() {
        String payload = GitHubPayloads.pullRequest("opened", GitHubPayloads.pr());

        assertThat(postWebhook("pull_request", UUID.randomUUID().toString(), payload, null))
                .hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(inboxCount()).isZero();
    }

    @Test
    void rejectsSignatureOfDifferentBody() {
        String signed = GitHubPayloads.pullRequest("opened", GitHubPayloads.pr());
        String sent = GitHubPayloads.pullRequest("opened", GitHubPayloads.pr().withTitle("fix: tampered"));

        assertThat(postWebhook("pull_request", UUID.randomUUID().toString(), sent, WebhookSigner.sign(signed)))
                .hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(inboxCount()).isZero();
    }

    @Test
    void rejectsPayloadOverConfiguredLimit() {
        // Test profile limit is 64KB.
        String payload = GitHubPayloads.pullRequest("opened", GitHubPayloads.pr().withBody("x".repeat(70_000)));

        assertThat(postWebhook("pull_request", UUID.randomUUID().toString(), payload))
                .hasStatus(HttpStatus.CONTENT_TOO_LARGE);
        assertThat(inboxCount()).isZero();
    }

    @Test
    void rejectsSignedBodyThatIsNotJson() {
        String payload = "not json";

        assertThat(postWebhook("pull_request", UUID.randomUUID().toString(), payload))
                .hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(inboxCount()).isZero();
    }

    @Test
    void rejectsMissingDeliveryHeader() {
        String payload = GitHubPayloads.ping();

        var result = mvc.post().uri("/webhooks/github")
                .header("X-GitHub-Event", "ping")
                .header("X-Hub-Signature-256", WebhookSigner.sign(payload))
                .content(payload)
                .exchange();

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(inboxCount()).isZero();
    }

    @Test
    void acceptsEventsWithoutActionOrInstallation() {
        String delivery = UUID.randomUUID().toString();

        assertThat(postWebhook("ping", delivery, GitHubPayloads.ping())).hasStatus(HttpStatus.ACCEPTED);

        Map<String, Object> row = jdbc.sql("select action, installation_id from webhook_inbox where delivery_id = :id")
                .param("id", delivery).query().singleRow();
        assertThat(row.get("action")).isNull();
        assertThat(row.get("installation_id")).isNull();
    }
}
