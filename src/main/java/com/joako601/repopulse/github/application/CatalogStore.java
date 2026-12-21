package com.joako601.repopulse.github.application;

import com.joako601.repopulse.github.domain.Installation;
import com.joako601.repopulse.github.domain.Issue;
import com.joako601.repopulse.github.domain.PullRequest;
import com.joako601.repopulse.github.domain.PullRequestReview;
import com.joako601.repopulse.github.domain.Repository;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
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

    /** Ids of the installations that are neither suspended nor deleted. */
    List<Long> findActiveInstallations();

    /** Ids of the installation's active repositories. */
    List<Long> findActiveRepositories(long installationId);

    /**
     * Inserts or updates the pull request unless the stored copy is newer. Line and file counts that
     * are null (some webhooks omit them) keep their stored value.
     *
     * @return {@code true} if the row was written, {@code false} if the stored state was newer
     */
    boolean savePullRequestIfNewer(PullRequest pullRequest);

    /** Records when the pull request stopped being a draft, keeping the earliest moment reported. */
    void recordReadyForReview(long pullRequestId, Instant at);

    /** Inserts or updates the review. A dismissed review stays dismissed, whatever arrives later. */
    void saveReview(PullRequestReview review);

    /**
     * Inserts or updates the issue unless the stored copy is newer or was deleted. A known first response
     * is kept, whatever arrives.
     *
     * @return {@code true} if the row was written
     */
    boolean saveIssueIfNewer(Issue issue);

    /**
     * Like {@link #saveIssueIfNewer}, for the copy of the issue that comes with a comment. GitHub's times
     * have a precision of one second, so closing with a comment gives both events the same one: on a tie
     * the stored state is kept, since only issue events tell that it changed.
     */
    boolean saveCommentedIssueIfNewer(Issue issue);

    /** Records a response to the issue, keeping the earliest one. */
    void recordIssueResponse(long issueId, Instant at);

    /** The stored issue was deleted or moved to another repository; later saves of it are ignored. */
    void markIssueDeleted(long issueId, Instant at);

    Optional<Installation> findInstallation(long id);

    Optional<Repository> findRepository(long id);

    Optional<PullRequest> findPullRequest(long repositoryId, int number);
}
