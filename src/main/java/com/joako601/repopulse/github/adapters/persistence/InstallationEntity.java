package com.joako601.repopulse.github.adapters.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "github_installation")
class InstallationEntity {

    @Id
    private Long id;

    @Column(name = "account_id")
    private Long accountId;

    @Column(name = "account_login")
    private String accountLogin;

    @Column(name = "account_type")
    private String accountType;

    @Column(name = "suspended_at")
    private Instant suspendedAt;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false, insertable = false, updatable = false)
    private Instant updatedAt;

    protected InstallationEntity() {
    }

    Long getId() {
        return id;
    }

    Long getAccountId() {
        return accountId;
    }

    String getAccountLogin() {
        return accountLogin;
    }

    String getAccountType() {
        return accountType;
    }

    Instant getSuspendedAt() {
        return suspendedAt;
    }

    Instant getDeletedAt() {
        return deletedAt;
    }
}
