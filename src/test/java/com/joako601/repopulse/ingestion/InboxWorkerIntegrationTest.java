package com.joako601.repopulse.ingestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.joako601.repopulse.ingestion.events.PullRequestWebhookReceived;
import com.joako601.repopulse.support.GitHubPayloads;
import com.joako601.repopulse.support.IntegrationTest;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

/**
 * End to end through the real scheduler: webhook → inbox → worker → domain event.
 */
class InboxWorkerIntegrationTest extends IntegrationTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(10);

    @Test
    void processesPullRequestDeliveryAndPublishesDomainEvent() {
        String delivery = UUID.randomUUID().toString();
        assertThat(postWebhook("pull_request", delivery, GitHubPayloads.pullRequest("opened", GitHubPayloads.pr())))
                .hasStatus(HttpStatus.ACCEPTED);

        await().atMost(TIMEOUT).until(() -> "PROCESSED".equals(inboxStatus(delivery)));

        assertThat(publishedEvents.ofType(PullRequestWebhookReceived.class))
                .singleElement()
                .satisfies(e -> {
                    assertThat(e.deliveryId()).isEqualTo(delivery);
                    assertThat(e.action()).isEqualTo("opened");
                    assertThat(e.pullRequest().number()).isEqualTo(7);
                });
    }

    @Test
    void duplicateDeliveryIsPublishedOnce() {
        String delivery = UUID.randomUUID().toString();
        String payload = GitHubPayloads.pullRequest("opened", GitHubPayloads.pr());

        postWebhook("pull_request", delivery, payload);
        postWebhook("pull_request", delivery, payload);

        await().atMost(TIMEOUT).until(() -> "PROCESSED".equals(inboxStatus(delivery)));
        assertThat(publishedEvents.ofType(PullRequestWebhookReceived.class)).hasSize(1);
    }

    @Test
    void marksUnhandledEventsIgnored() {
        String delivery = UUID.randomUUID().toString();

        postWebhook("ping", delivery, GitHubPayloads.ping());

        await().atMost(TIMEOUT).until(() -> "IGNORED".equals(inboxStatus(delivery)));
        assertThat(publishedEvents.ofType(PullRequestWebhookReceived.class)).isEmpty();
    }

    @Test
    void invalidPayloadFailsPermanentlyWithoutRetrying() {
        String delivery = UUID.randomUUID().toString();

        postWebhook("pull_request", delivery, """
                {"action":"opened","installation":{"id":1}}""");

        await().atMost(TIMEOUT).until(() -> "FAILED".equals(inboxStatus(delivery)));
        Map<String, Object> row = jdbc.sql("""
                        select attempts, last_error, next_attempt_at = 'infinity'::timestamptz as parked
                        from webhook_inbox where delivery_id = :id
                        """)
                .param("id", delivery).query().singleRow();
        assertThat(row.get("attempts")).isEqualTo(1);
        assertThat(row.get("parked")).isEqualTo(true);
        assertThat((String) row.get("last_error")).contains("InvalidWebhookPayloadException");
    }
}
