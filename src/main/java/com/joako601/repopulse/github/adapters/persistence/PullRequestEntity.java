package com.joako601.repopulse.github.adapters.persistence;

import com.joako601.repopulse.github.domain.PullRequestState;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "github_pull_request")
class PullRequestEntity {

    @Id
    private Long id;

    @Column(name = "repository_id", nullable = false)
    private Long repositoryId;

    @Column(nullable = false)
    private Integer number;

    @Column(nullable = false, columnDefinition = "text")
    private String title;

    @Column(name = "author_login")
    private String authorLogin;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PullRequestState state;

    @Column(nullable = false)
    private boolean draft;

    private Integer additions;

    private Integer deletions;

    @Column(name = "changed_files")
    private Integer changedFiles;

    @Column(name = "head_sha")
    private String headSha;

    @Column(name = "base_ref")
    private String baseRef;

    @Column(name = "opened_at", nullable = false)
    private Instant openedAt;

    @Column(name = "merged_at")
    private Instant mergedAt;

    @Column(name = "closed_at")
    private Instant closedAt;

    @Column(name = "gh_updated_at", nullable = false)
    private Instant gitHubUpdatedAt;

    @Column(name = "merge_commit_sha")
    private String mergeCommitSha;

    @Column(name = "breaking_change", nullable = false)
    private boolean breakingChange;

    @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false, insertable = false, updatable = false)
    private Instant updatedAt;

    protected PullRequestEntity() {
    }

    Long getId() {
        return id;
    }

    Long getRepositoryId() {
        return repositoryId;
    }

    Integer getNumber() {
        return number;
    }

    String getTitle() {
        return title;
    }

    String getAuthorLogin() {
        return authorLogin;
    }

    PullRequestState getState() {
        return state;
    }

    boolean isDraft() {
        return draft;
    }

    Integer getAdditions() {
        return additions;
    }

    Integer getDeletions() {
        return deletions;
    }

    Integer getChangedFiles() {
        return changedFiles;
    }

    String getHeadSha() {
        return headSha;
    }

    String getBaseRef() {
        return baseRef;
    }

    Instant getOpenedAt() {
        return openedAt;
    }

    Instant getMergedAt() {
        return mergedAt;
    }

    Instant getClosedAt() {
        return closedAt;
    }

    Instant getGitHubUpdatedAt() {
        return gitHubUpdatedAt;
    }

    String getMergeCommitSha() {
        return mergeCommitSha;
    }

    boolean isBreakingChange() {
        return breakingChange;
    }
}
