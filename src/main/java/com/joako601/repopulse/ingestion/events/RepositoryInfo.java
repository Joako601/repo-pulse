package com.joako601.repopulse.ingestion.events;

import com.joako601.repopulse.shared.RepositoryRef;

/**
 * Repository as described in a webhook payload.
 */
public record RepositoryInfo(
        long id, String owner, String name, String fullName, boolean isPrivate, String defaultBranch) {

    public RepositoryRef ref(long installationId) {
        return new RepositoryRef(installationId, owner, name);
    }
}
