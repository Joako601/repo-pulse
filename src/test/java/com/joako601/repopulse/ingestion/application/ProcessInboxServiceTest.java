package com.joako601.repopulse.ingestion.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.joako601.repopulse.ingestion.config.InboxProperties;
import com.joako601.repopulse.ingestion.domain.IncomingWebhook;
import com.joako601.repopulse.ingestion.domain.InboxEvent;
import com.joako601.repopulse.ingestion.domain.InboxStatus;
import com.joako601.repopulse.support.GitHubPayloads;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

class ProcessInboxServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-01T12:00:00Z");

    private final InMemoryInboxStore store = new InMemoryInboxStore();
    private final FlakyPublisher publisher = new FlakyPublisher();
    private final ProcessInboxService service = new ProcessInboxService(
            store,
            new WebhookEventTranslator(JsonMapper.builder().build()),
            publisher,
            new DirectTransactionTemplate(),
            new InboxProperties(true, Duration.ofSeconds(1), 10, 3, Duration.ofSeconds(10), Duration.ofMinutes(1),
                    Duration.ofDays(30), Duration.ofHours(1)),
            Clock.fixed(NOW, ZoneOffset.UTC),
            new SimpleMeterRegistry());

    @Test
    void returnsFalseWhenNothingIsDue() {
        assertThat(service.processNext()).isFalse();
    }

    @Test
    void publishesEventAndMarksProcessed() {
        long id = store.add("pull_request", GitHubPayloads.pullRequest("opened", GitHubPayloads.pr()));

        assertThat(service.processNext()).isTrue();

        assertThat(store.row(id).status).isEqualTo(InboxStatus.PROCESSED);
        assertThat(publisher.published).hasSize(1);
    }

    @Test
    void marksUnhandledEventsIgnored() {
        long id = store.add("ping", GitHubPayloads.ping());

        service.processNext();

        assertThat(store.row(id).status).isEqualTo(InboxStatus.IGNORED);
        assertThat(publisher.published).isEmpty();
    }

    @Test
    void schedulesRetryWithBackoffOnTransientFailure() {
        long id = store.add("pull_request", GitHubPayloads.pullRequest("opened", GitHubPayloads.pr()));
        publisher.failuresLeft = 1;

        service.processNext();

        var row = store.row(id);
        assertThat(row.status).isEqualTo(InboxStatus.FAILED);
        assertThat(row.attempts).isEqualTo(1);
        assertThat(row.nextAttemptAt).isEqualTo(NOW.plusSeconds(10));
        assertThat(row.lastError).contains("IllegalStateException").contains("publisher down");
    }

    @Test
    void givesUpAfterMaxAttempts() {
        long id = store.add("pull_request", GitHubPayloads.pullRequest("opened", GitHubPayloads.pr()));
        publisher.failuresLeft = Integer.MAX_VALUE;

        for (int i = 0; i < 3; i++) {
            store.row(id).nextAttemptAt = NOW; // make it due again
            service.processNext();
        }

        var row = store.row(id);
        assertThat(row.attempts).isEqualTo(3);
        assertThat(row.nextAttemptAt).isNull();
        assertThat(service.processNext()).isFalse();
    }

    @Test
    void failsPermanentlyOnInvalidPayload() {
        long id = store.add("pull_request", "{\"action\":\"opened\"}");

        service.processNext();

        var row = store.row(id);
        assertThat(row.status).isEqualTo(InboxStatus.FAILED);
        assertThat(row.attempts).isEqualTo(1);
        assertThat(row.nextAttemptAt).isNull();
        assertThat(publisher.published).isEmpty();
    }

    /** Executes callbacks directly; transaction semantics are covered by the integration test. */
    static class DirectTransactionTemplate extends TransactionTemplate {
        @Override
        public <T> T execute(TransactionCallback<T> action) {
            TransactionStatus status = new SimpleTransactionStatus();
            return action.doInTransaction(status);
        }
    }

    static class FlakyPublisher implements ApplicationEventPublisher {
        final List<Object> published = new ArrayList<>();
        int failuresLeft;

        @Override
        public void publishEvent(Object event) {
            if (failuresLeft > 0) {
                failuresLeft--;
                throw new IllegalStateException("publisher down");
            }
            published.add(event);
        }
    }

    static class InMemoryInboxStore implements InboxStore {

        @Override
        public int deleteFinishedBefore(Instant threshold, int limit) {
            throw new UnsupportedOperationException();
        }

        static class Row {
            final InboxEvent event;
            InboxStatus status = InboxStatus.PENDING;
            int attempts;
            Instant nextAttemptAt = NOW;
            String lastError;

            Row(InboxEvent event) {
                this.event = event;
            }
        }

        private final Map<Long, Row> rows = new HashMap<>();
        private long sequence;

        long add(String eventType, String payload) {
            long id = ++sequence;
            rows.put(id, new Row(new InboxEvent(id, "delivery-" + id, eventType, null, payload, 0)));
            return id;
        }

        Row row(long id) {
            return rows.get(id);
        }

        @Override
        public boolean saveIfAbsent(IncomingWebhook webhook) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<InboxEvent> claimNext(Instant now, int maxAttempts) {
            return rows.values().stream()
                    .filter(r -> r.status == InboxStatus.PENDING || r.status == InboxStatus.FAILED)
                    .filter(r -> r.nextAttemptAt != null && !r.nextAttemptAt.isAfter(now))
                    .filter(r -> r.attempts < maxAttempts)
                    .findFirst()
                    .map(r -> new InboxEvent(r.event.id(), r.event.deliveryId(), r.event.eventType(),
                            r.event.action(), r.event.payloadJson(), r.attempts));
        }

        @Override
        public void markProcessed(long id, Instant processedAt) {
            rows.get(id).status = InboxStatus.PROCESSED;
        }

        @Override
        public void markIgnored(long id, Instant processedAt) {
            rows.get(id).status = InboxStatus.IGNORED;
        }

        @Override
        public void markFailed(long id, int attempts, Instant nextAttemptAt, String error) {
            Row row = rows.get(id);
            row.status = InboxStatus.FAILED;
            row.attempts = attempts;
            row.nextAttemptAt = nextAttemptAt;
            row.lastError = error;
        }
    }
}
