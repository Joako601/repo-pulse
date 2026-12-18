package com.joako601.repopulse.github.adapters.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "github_repository")
class RepositoryEntity {

    @Id
    private Long id;

    @Column(name = "installation_id")
    private Long installationId;

    @Column(nullable = false)
    private String owner;

    @Column(nullable = false)
    private String name;

    @Column(name = "full_name", nullable = false)
    private String fullName;

    @Column(name = "private", nullable = false)
    private boolean isPrivate;

    @Column(name = "default_branch")
    private String defaultBranch;

    @Column(nullable = false)
    private boolean active;

    @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false, insertable = false, updatable = false)
    private Instant updatedAt;

    protected RepositoryEntity() {
    }

    Long getId() {
        return id;
    }

    Long getInstallationId() {
        return installationId;
    }

    String getOwner() {
        return owner;
    }

    String getName() {
        return name;
    }

    boolean isPrivate() {
        return isPrivate;
    }

    String getDefaultBranch() {
        return defaultBranch;
    }

    boolean isActive() {
        return active;
    }
}
