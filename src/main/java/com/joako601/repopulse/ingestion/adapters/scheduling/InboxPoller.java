package com.joako601.repopulse.ingestion.adapters.scheduling;

import com.joako601.repopulse.ingestion.application.ProcessInboxService;
import com.joako601.repopulse.ingestion.config.InboxProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Drives the inbox worker. Each round drains up to {@code batch-size} due events, then waits
 * {@code poll-interval} (fixed delay, so rounds never overlap on one instance).
 */
@Component
@ConditionalOnBooleanProperty(name = "app.inbox.worker-enabled", matchIfMissing = true)
class InboxPoller {

    private static final Logger log = LoggerFactory.getLogger(InboxPoller.class);

    private final ProcessInboxService processInboxService;
    private final int batchSize;

    InboxPoller(ProcessInboxService processInboxService, InboxProperties properties) {
        this.processInboxService = processInboxService;
        this.batchSize = properties.batchSize();
    }

    @Scheduled(fixedDelayString = "${app.inbox.poll-interval:1s}")
    void poll() {
        try {
            for (int i = 0; i < batchSize && processInboxService.processNext(); i++) {
                // keep draining while events are due
            }
        } catch (RuntimeException e) {
            log.error("Inbox polling round failed; will retry on the next round", e);
        }
    }
}
