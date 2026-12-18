package com.joako601.repopulse.github.domain;

import java.util.Objects;

/**
 * A repository the App can access.
 */
public record Repository(
        long id, long installationId, String owner, String name, boolean isPrivate, String defaultBranch) {

    public Repository {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(name, "name");
    }

    public String fullName() {
        return owner + "/" + name;
    }
}
