package com.joako601.repopulse.ingestion.adapters.scheduling;

import com.joako601.repopulse.ingestion.application.PurgeInboxService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Deletes old webhooks periodically, on the same instances that process the inbox.
 */
@Component
@ConditionalOnBooleanProperty(name = "app.inbox.worker-enabled", matchIfMissing = true)
class InboxCleanupJob {

    private static final Logger log = LoggerFactory.getLogger(InboxCleanupJob.class);

    private final PurgeInboxService purgeInbox;

    InboxCleanupJob(PurgeInboxService purgeInbox) {
        this.purgeInbox = purgeInbox;
    }

    @Scheduled(initialDelayString = "${app.inbox.cleanup-interval:1h}", fixedDelayString = "${app.inbox.cleanup-interval:1h}")
    void run() {
        try {
            purgeInbox.purge();
        } catch (RuntimeException e) {
            log.error("Deleting old webhooks failed; will retry on the next round", e);
        }
    }
}
