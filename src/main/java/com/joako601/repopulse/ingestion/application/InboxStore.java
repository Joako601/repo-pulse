package com.joako601.repopulse.ingestion.application;

import com.joako601.repopulse.ingestion.domain.IncomingWebhook;
import com.joako601.repopulse.ingestion.domain.InboxEvent;
import java.time.Instant;
import java.util.Optional;

/**
 * Persistence port of the webhook inbox.
 */
public interface InboxStore {

    /**
     * Stores the delivery unless one with the same delivery id already exists.
     *
     * @return {@code true} if stored, {@code false} if it was a duplicate
     */
    boolean saveIfAbsent(IncomingWebhook webhook);

    /**
     * Locks and returns the oldest event that is due for (re)processing, skipping rows locked by
     * other workers. Must be called inside a transaction; the lock lasts until it ends.
     */
    Optional<InboxEvent> claimNext(Instant now, int maxAttempts);

    void markProcessed(long id, Instant processedAt);

    void markIgnored(long id, Instant processedAt);

    /**
     * Records a failed attempt. A {@code null} {@code nextAttemptAt} means no further retries.
     * Only applies while the row is still pending or failed, so it never overwrites a success.
     */
    void markFailed(long id, int attempts, Instant nextAttemptAt, String error);

    /**
     * Deletes up to {@code limit} processed or ignored webhooks that finished before the given moment.
     *
     * @return how many were deleted
     */
    int deleteFinishedBefore(Instant threshold, int limit);
}
