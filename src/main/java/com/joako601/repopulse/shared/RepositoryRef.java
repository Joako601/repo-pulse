package com.joako601.repopulse.shared;

import java.util.Objects;

/**
 * Identifies a repository together with the GitHub App installation that grants access to it.
 * Every call to the GitHub API on behalf of a repository needs both.
 */
public record RepositoryRef(long installationId, String owner, String name) {

    public RepositoryRef {
        if (installationId <= 0) {
            throw new IllegalArgumentException("installationId must be positive");
        }
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(name, "name");
    }

    public String fullName() {
        return owner + "/" + name;
    }

    @Override
    public String toString() {
        return fullName() + " (installation " + installationId + ")";
    }
}
