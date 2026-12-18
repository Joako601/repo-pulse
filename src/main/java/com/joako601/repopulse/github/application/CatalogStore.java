package com.joako601.repopulse.github.application;

import com.joako601.repopulse.github.domain.Installation;
import com.joako601.repopulse.github.domain.PullRequest;
import com.joako601.repopulse.github.domain.Repository;
import java.time.Instant;
import java.util.Collection;
import java.util.Optional;

/**
 * Persistence port of the GitHub catalog. Writes are idempotent upserts, because webhooks can be
 * redelivered and asynchronous listeners can see events out of order.
 */
public interface CatalogStore {

    /** Creates the installation if unknown; known account data is never overwritten with nulls. */
    void saveInstallation(Installation installation);

    void markInstallationSuspended(long installationId, Instant at);

    void markInstallationActive(long installationId);

    /** Marks the installation deleted and deactivates all of its repositories. */
    void markInstallationDeleted(long installationId, Instant at);

    /** Inserts or updates the repository and marks it active. */
    void saveRepository(Repository repository);

    void deactivateRepositories(Collection<Long> repositoryIds);

    /**
     * Inserts or updates the pull request unless the stored copy is newer.
     *
     * @return {@code true} if the row was written, {@code false} if the stored state was newer
     */
    boolean savePullRequestIfNewer(PullRequest pullRequest);

    Optional<Installation> findInstallation(long id);

    Optional<Repository> findRepository(long id);

    Optional<PullRequest> findPullRequest(long repositoryId, int number);
}
