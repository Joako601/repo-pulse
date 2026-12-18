package com.joako601.repopulse.ingestion.application;

import com.joako601.repopulse.ingestion.config.InboxProperties;
import java.time.Clock;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Use case: delete finished webhooks once their retention period is over. Failed ones stay, because
 * their payload is needed to find out what went wrong.
 */
@Service
public class PurgeInboxService {

    private static final Logger log = LoggerFactory.getLogger(PurgeInboxService.class);
    /** Small batches, so the deletion never holds locks or writes a lot of WAL at once. */
    private static final int BATCH_SIZE = 1_000;

    private final InboxStore inboxStore;
    private final InboxProperties properties;
    private final Clock clock;

    public PurgeInboxService(InboxStore inboxStore, InboxProperties properties, Clock clock) {
        this.inboxStore = inboxStore;
        this.properties = properties;
        this.clock = clock;
    }

    /** @return how many webhooks were deleted */
    public int purge() {
        Instant threshold = clock.instant().minus(properties.retention());
        int total = 0;
        int deleted;
        do {
            deleted = inboxStore.deleteFinishedBefore(threshold, BATCH_SIZE);
            total += deleted;
        } while (deleted == BATCH_SIZE);
        if (total > 0) {
            log.info("Deleted {} webhooks finished before {}", total, threshold);
        }
        return total;
    }
}
