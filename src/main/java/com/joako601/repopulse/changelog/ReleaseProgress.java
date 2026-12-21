package com.joako601.repopulse.changelog;

import com.joako601.repopulse.github.PullRequestCatalog.CatalogRepository;
import java.time.Instant;

/**
 * Public port for other modules: how far a repository has moved since its last version. It asks GitHub.
 */
public interface ReleaseProgress {

    /** @throws com.joako601.repopulse.github.GitHubApiException if GitHub cannot answer */
    Progress of(CatalogRepository repository);

    /**
     * @param lastVersion       its tag; null if there is no version yet
     * @param lastReleasedAt    null if there is no version or nothing has changed since
     * @param unreleasedChanges pull requests, and commits without one, since the last version
     */
    record Progress(String lastVersion, Instant lastReleasedAt, int unreleasedChanges) {
    }
}
