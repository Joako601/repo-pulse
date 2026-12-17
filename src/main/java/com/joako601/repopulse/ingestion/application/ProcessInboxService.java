package com.joako601.repopulse.ingestion.application;

import com.joako601.repopulse.ingestion.config.InboxProperties;
import com.joako601.repopulse.ingestion.domain.InboxEvent;
import com.joako601.repopulse.ingestion.domain.RetryPolicy;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Use case: process the next due inbox event.
 *
 * <p>Claiming the row, publishing the domain event and marking the row processed happen in one
 * transaction. Spring Modulith's event publication registry writes the publication in that same
 * transaction, so "row processed" and "event recorded for every listener" commit atomically; the
 * listeners themselves run asynchronously after commit.
 *
 * <p>If processing throws, that transaction is rolled back (it may already be rollback-only) and the
 * failure is recorded with a separate statement, applying the retry policy.
 */
@Service
public class ProcessInboxService {

    private static final Logger log = LoggerFactory.getLogger(ProcessInboxService.class);

    private final InboxStore inboxStore;
    private final WebhookEventTranslator translator;
    private final ApplicationEventPublisher eventPublisher;
    private final TransactionTemplate transactionTemplate;
    private final RetryPolicy retryPolicy;
    private final Clock clock;
    private final MeterRegistry meterRegistry;

    public ProcessInboxService(InboxStore inboxStore, WebhookEventTranslator translator,
            ApplicationEventPublisher eventPublisher, TransactionTemplate transactionTemplate,
            InboxProperties properties, Clock clock, MeterRegistry meterRegistry) {
        this.inboxStore = inboxStore;
        this.translator = translator;
        this.eventPublisher = eventPublisher;
        this.transactionTemplate = transactionTemplate;
        this.retryPolicy = properties.retryPolicy();
        this.clock = clock;
        this.meterRegistry = meterRegistry;
    }

    /**
     * @return {@code true} if an event was claimed (successfully or not), {@code false} if none was due
     */
    public boolean processNext() {
        AtomicReference<InboxEvent> claimed = new AtomicReference<>();
        try {
            Boolean found = transactionTemplate.execute(status -> {
                Optional<InboxEvent> next = inboxStore.claimNext(clock.instant(), retryPolicy.maxAttempts());
                next.ifPresent(event -> {
                    claimed.set(event);
                    process(event);
                });
                return next.isPresent();
            });
            return Boolean.TRUE.equals(found);
        } catch (RuntimeException e) {
            InboxEvent event = claimed.get();
            if (event == null) {
                throw e; // claiming itself failed (e.g. database unavailable): nothing to record
            }
            recordFailure(event, e);
            return true;
        } finally {
            MDC.remove("deliveryId");
        }
    }

    private void process(InboxEvent event) {
        MDC.put("deliveryId", event.deliveryId());
        Instant now = clock.instant();
        Optional<Object> domainEvent = translator.translate(event);
        if (domainEvent.isPresent()) {
            eventPublisher.publishEvent(domainEvent.get());
            inboxStore.markProcessed(event.id(), now);
            count(event, "processed");
            log.debug("Processed inbox event {}", event);
        } else {
            inboxStore.markIgnored(event.id(), now);
            count(event, "ignored");
            log.debug("Ignored inbox event without handler {}", event);
        }
    }

    private void recordFailure(InboxEvent event, RuntimeException error) {
        int attempts = event.attempts() + 1;
        boolean permanent = error instanceof InvalidWebhookPayloadException;
        Instant nextAttemptAt = permanent ? null : retryPolicy.nextAttemptAt(attempts, clock.instant()).orElse(null);
        String message = error.getClass().getSimpleName() + ": " + error.getMessage();

        inboxStore.markFailed(event.id(), attempts, nextAttemptAt, message);
        count(event, nextAttemptAt == null ? "dead" : "retry");

        if (nextAttemptAt == null) {
            log.error("Inbox event failed permanently after {} attempt(s): {} ({})", attempts, event, message);
        } else {
            log.warn("Inbox event failed (attempt {}), retrying at {}: {} ({})", attempts, nextAttemptAt, event, message);
        }
    }

    private void count(InboxEvent event, String outcome) {
        meterRegistry.counter("inbox.events", "event", event.eventType(), "outcome", outcome).increment();
    }
}
