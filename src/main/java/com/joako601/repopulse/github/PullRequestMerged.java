package com.joako601.repopulse.github;

import com.joako601.repopulse.shared.RepositoryRef;

/**
 * A pull request was merged, or one already merged was edited. Published in the transaction that stores
 * it, so listeners find it in {@link PullRequestCatalog}. Importing the history does not publish it.
 *
 * @param intoDefaultBranch whether it was merged into the repository's main branch
 */
public record PullRequestMerged(long repositoryId, RepositoryRef repository, int number, boolean intoDefaultBranch) {
}
