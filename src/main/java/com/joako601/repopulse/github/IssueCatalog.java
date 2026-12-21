package com.joako601.repopulse.github;

import com.joako601.repopulse.github.PullRequestCatalog.ImportStatus;
import java.time.Instant;
import java.util.List;

/**
 * Public port to read the stored issues. It only queries the local database and never calls GitHub.
 * Issues opened by bots, deleted or moved to another repository are left out.
 */
public interface IssueCatalog {

    /** Import progress of the issues, which is separate from that of the pull requests. */
    ImportStatus importStatus(long repositoryId);

    /** Opened within the period ({@code to} is exclusive), open or not. */
    List<CatalogIssue> findIssuesOpenedIn(long repositoryId, Instant from, Instant to);

    List<CatalogIssue> findOpenIssues(long repositoryId);

    /** @param firstResponseAt first comment by someone other than the author or a bot; null if none */
    record CatalogIssue(int number, Instant openedAt, Instant closedAt, Instant firstResponseAt) {
    }
}
