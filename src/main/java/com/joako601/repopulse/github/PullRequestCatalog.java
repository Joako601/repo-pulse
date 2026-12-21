package com.joako601.repopulse.github;

import com.joako601.repopulse.shared.RepositoryRef;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Public port to read the stored repositories and pull requests. It only queries the local database
 * and never calls GitHub.
 */
public interface PullRequestCatalog {

    /** Repositories the App can access, by name. */
    List<CatalogRepository> repositories();

    /** An accessible repository; names are not case-sensitive, as on GitHub. */
    Optional<CatalogRepository> findRepository(String owner, String name);

    Optional<CatalogRepository> findRepository(long id);

    /** Pull requests opened, merged or closed within the period ({@code to} is exclusive). */
    List<CatalogPullRequest> findPullRequestsActiveIn(long repositoryId, Instant from, Instant to);

    int countOpenPullRequests(long repositoryId);

    /** Open pull requests without any change since the given moment, drafts included. */
    int countOpenPullRequestsNotUpdatedSince(long repositoryId, Instant since);

    /** Titles of the pull requests merged within the period ({@code to} is exclusive). */
    List<String> findMergedTitles(long repositoryId, Instant from, Instant to);

    /** Pull requests merged into the branch, in the order they were merged. */
    List<CatalogMergedPullRequest> findMergedPullRequests(long repositoryId, String baseBranch);

    /**
     * @param dataSince    everything that happened from this moment on is (or will be) imported; null if
     *                     the import is not scheduled yet
     * @param lastSyncedAt end of the last complete import; null if none finished
     */
    record CatalogRepository(long id, long installationId, String owner, String name, boolean isPrivate,
            ImportStatus importStatus, Instant dataSince, Instant lastSyncedAt) {

        public RepositoryRef ref() {
            return new RepositoryRef(installationId, owner, name);
        }
    }

    enum ImportStatus {
        /** The history is being imported for the first time; data is partial. */
        IMPORTING,
        /** The first import keeps failing and is being retried; data is partial. */
        FAILING,
        COMPLETE
    }

    /**
     * @param authorLogin      null if the account was deleted
     * @param readyForReviewAt when it first stopped being a draft; null if it never was one
     * @param additions        null if unknown, like {@code deletions}
     */
    record CatalogPullRequest(int number, String authorLogin, Instant openedAt, Instant readyForReviewAt,
            Instant mergedAt, Instant closedAt, Integer additions, Integer deletions, List<CatalogReview> reviews) {
    }

    /** @param mergeCommitSha null only until the history import completes it */
    record CatalogMergedPullRequest(int number, String title, boolean breakingChange, String mergeCommitSha) {
    }

    /** @param reviewerLogin null if the account was deleted */
    record CatalogReview(String reviewerLogin, boolean reviewerIsBot, Instant submittedAt) {
    }
}
