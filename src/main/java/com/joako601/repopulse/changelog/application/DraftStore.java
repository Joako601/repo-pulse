package com.joako601.repopulse.changelog.application;

import java.time.Instant;
import java.util.Optional;

/**
 * Persistence port for the draft releases to update. A worker claims one for a limited time (a lease)
 * because it calls GitHub in between; results of a worker whose lease was taken over are discarded.
 */
public interface DraftStore {

    /** Asks for an update at {@code dueAt}, or earlier if one was already due before. */
    void requestUpdate(long repositoryId, Instant now, Instant dueAt);

    /** Claims the update that has been due the longest. */
    Optional<Task> claimNext(Instant now, Instant leaseUntil);

    /** Ends the update. If another was requested in the meantime, that one stays due. */
    void complete(Task task, Long releaseId);

    /** Puts the update off without counting a failure. */
    void postpone(Task task, Instant until);

    void fail(Task task, Instant nextRunAt, String error);

    /**
     * A claimed update.
     *
     * @param releaseId   the current draft on GitHub; null if there was none
     * @param requestedAt tells requests that arrive while this one is being processed
     * @param failures    consecutive failures so far
     * @param leaseUntil  identifies this claim
     */
    record Task(long repositoryId, Long releaseId, Instant requestedAt, int failures, Instant leaseUntil) {
    }
}
