package com.joako601.repopulse.shared.events;

import com.joako601.repopulse.shared.ExponentialBackoff;
import java.time.Clock;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.modulith.events.AbandonPolicy;
import org.springframework.modulith.events.EventPublication;
import org.springframework.modulith.events.FailedEventPublications;
import org.springframework.modulith.events.ResubmissionOptions;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Retries module listeners that failed (e.g. GitHub unavailable or rate-limited while labeling).
 *
 * <p>Spring Modulith keeps a publication per listener; when the listener throws, the publication is
 * marked failed. This job resubmits failed publications with exponential backoff based on their
 * attempt count and abandons them after {@code max-attempts}, leaving them in
 * {@code event_publication} with status ABANDONED for inspection.
 */
@Component
@ConditionalOnBooleanProperty(name = "app.events.resubmission-enabled", matchIfMissing = true)
class FailedEventResubmitter {

    private static final Logger log = LoggerFactory.getLogger(FailedEventResubmitter.class);

    private final FailedEventPublications failedPublications;
    private final EventRetryProperties properties;
    private final ExponentialBackoff backoff;
    private final Clock clock;

    FailedEventResubmitter(FailedEventPublications failedPublications, EventRetryProperties properties, Clock clock) {
        this.failedPublications = failedPublications;
        this.properties = properties;
        this.backoff = new ExponentialBackoff(properties.backoffBase(), properties.backoffMax());
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${app.events.interval:30s}", initialDelayString = "${app.events.interval:30s}")
    void resubmitFailed() {
        try {
            failedPublications.applyAbandonPolicy(this::abandonWhenExhausted);
            Instant now = clock.instant();
            failedPublications.resubmit(ResubmissionOptions.defaults()
                    .withBatchSize(100)
                    .withFilter(publication -> isDue(publication, now)));
        } catch (RuntimeException e) {
            log.error("Resubmitting failed event publications failed; will retry", e);
        }
    }

    private AbandonPolicy.Decision abandonWhenExhausted(EventPublication publication) {
        if (publication.getCompletionAttempts() >= properties.maxAttempts()) {
            log.error("Abandoning event publication {} ({}) after {} attempts", publication.getIdentifier(),
                    publication.getEvent().getClass().getSimpleName(), publication.getCompletionAttempts());
            return AbandonPolicy.Decision.ABANDON;
        }
        return AbandonPolicy.Decision.RETAIN;
    }

    boolean isDue(EventPublication publication, Instant now) {
        int attempts = Math.max(1, publication.getCompletionAttempts());
        if (attempts >= properties.maxAttempts()) {
            return false;
        }
        return !now.isBefore(publication.getLastPublicationDate().plus(backoff.delayAfter(attempts)));
    }
}
