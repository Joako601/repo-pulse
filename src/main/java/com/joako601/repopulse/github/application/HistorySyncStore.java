package com.joako601.repopulse.github.application;

import com.joako601.repopulse.shared.RepositoryRef;
import java.time.Instant;
import java.util.Collection;
import java.util.Optional;

/**
 * Persistence port for the progress of history imports.
 *
 * <p>A worker claims an import for a limited time (a lease) instead of holding a database lock,
 * because it calls GitHub in between. The methods that save progress do nothing and return
 * {@code false} if the lease was taken over or the import was restarted in the meantime.
 */
public interface HistorySyncStore {

    /** Schedules the imports, one per {@link HistoryKind}, that active repositories do not have yet. */
    int enqueueNewRepositories(Instant now, Instant since);

    /** Claims the import that has been due the longest, skipping suspended installations. */
    Optional<Task> claimNext(Instant now, Instant leaseUntil);

    /** Stores the position of the next page and releases the import, which stays paused if it was postponed. */
    boolean advance(Task task, String nextCursor, Instant now);

    /** Ends the current pass; the next one covers changes from {@code nextSince} on. */
    boolean complete(Task task, Instant now, Instant nextSince, Instant nextRunAt);

    /** Records a failure. With {@code restartPass} the pass starts over, in case its cursor is the problem. */
    void fail(Task task, Instant nextRunAt, boolean restartPass, String error);

    /** Releases the import and delays every import of the installation, whose quota they share. */
    void postpone(Task task, Instant until);

    /** Forgets the progress, so the repositories are imported from scratch if they are active again. */
    void reset(Collection<Long> repositoryIds);

    void resetInstallation(long installationId);

    /**
     * A claimed page of work.
     *
     * @param since      the pass ends at entries last updated before this moment
     * @param cursor     null for the first page of the pass
     * @param failures   consecutive failures so far
     * @param leaseUntil identifies this claim
     */
    record Task(long repositoryId, HistoryKind kind, RepositoryRef repository, Instant since, Instant passStartedAt, String cursor,
            int failures, Instant leaseUntil) {
    }
}
