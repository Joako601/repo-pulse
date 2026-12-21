package com.joako601.repopulse.github.adapters.persistence;

import com.joako601.repopulse.github.application.CatalogStore;
import com.joako601.repopulse.github.domain.Installation;
import com.joako601.repopulse.github.domain.Issue;
import com.joako601.repopulse.github.domain.PullRequest;
import com.joako601.repopulse.github.domain.PullRequestReview;
import com.joako601.repopulse.github.domain.Repository;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Catalog persistence. Writes are single SQL upserts ({@code INSERT ... ON CONFLICT}) so concurrent
 * or redelivered events cannot produce duplicate-key errors, and stale pull request events are
 * discarded atomically by comparing GitHub's {@code updated_at}. Reads use the JPA entities.
 */
@Component
class CatalogPersistenceAdapter implements CatalogStore {

    private final JdbcClient jdbc;
    private final InstallationJpaRepository installations;
    private final RepositoryJpaRepository repositories;
    private final PullRequestJpaRepository pullRequests;

    CatalogPersistenceAdapter(JdbcClient jdbc, InstallationJpaRepository installations,
            RepositoryJpaRepository repositories, PullRequestJpaRepository pullRequests) {
        this.jdbc = jdbc;
        this.installations = installations;
        this.repositories = repositories;
        this.pullRequests = pullRequests;
    }

    @Override
    public void saveInstallation(Installation installation) {
        jdbc.sql("""
                        insert into github_installation (id, account_id, account_login, account_type)
                        values (:id, :accountId, :accountLogin, :accountType)
                        on conflict (id) do update set
                            account_id    = coalesce(excluded.account_id, github_installation.account_id),
                            account_login = coalesce(excluded.account_login, github_installation.account_login),
                            account_type  = coalesce(excluded.account_type, github_installation.account_type),
                            updated_at    = now()
                        """)
                .param("id", installation.id())
                .param("accountId", installation.accountId(), Types.BIGINT)
                .param("accountLogin", installation.accountLogin(), Types.VARCHAR)
                .param("accountType", installation.accountType(), Types.VARCHAR)
                .update();
    }

    @Override
    public void markInstallationSuspended(long installationId, Instant at) {
        jdbc.sql("update github_installation set suspended_at = :at, updated_at = now() where id = :id")
                .param("at", utc(at))
                .param("id", installationId)
                .update();
    }

    @Override
    public void markInstallationActive(long installationId) {
        jdbc.sql("""
                        update github_installation
                        set suspended_at = null, deleted_at = null, updated_at = now()
                        where id = :id
                        """)
                .param("id", installationId)
                .update();
    }

    @Override
    public void markInstallationDeleted(long installationId, Instant at) {
        jdbc.sql("update github_installation set deleted_at = :at, updated_at = now() where id = :id")
                .param("at", utc(at))
                .param("id", installationId)
                .update();
        jdbc.sql("update github_repository set active = false, updated_at = now() where installation_id = :id")
                .param("id", installationId)
                .update();
    }

    @Override
    public void saveRepository(Repository repository) {
        jdbc.sql("""
                        insert into github_repository
                            (id, installation_id, owner, name, full_name, private, default_branch, active)
                        values (:id, :installationId, :owner, :name, :fullName, :private, :defaultBranch, true)
                        on conflict (id) do update set
                            installation_id = excluded.installation_id,
                            owner           = excluded.owner,
                            name            = excluded.name,
                            full_name       = excluded.full_name,
                            private         = excluded.private,
                            default_branch  = coalesce(excluded.default_branch, github_repository.default_branch),
                            active          = true,
                            updated_at      = now()
                        """)
                .param("id", repository.id())
                .param("installationId", repository.installationId())
                .param("owner", repository.owner())
                .param("name", repository.name())
                .param("fullName", repository.fullName())
                .param("private", repository.isPrivate())
                .param("defaultBranch", repository.defaultBranch(), Types.VARCHAR)
                .update();
    }

    @Override
    public void deactivateRepositories(Collection<Long> repositoryIds) {
        if (repositoryIds.isEmpty()) {
            return;
        }
        jdbc.sql("update github_repository set active = false, updated_at = now() where id in (:ids)")
                .param("ids", repositoryIds)
                .update();
    }

    @Override
    public List<Long> findActiveInstallations() {
        return jdbc.sql("select id from github_installation where suspended_at is null and deleted_at is null order by id")
                .query(Long.class).list();
    }

    @Override
    public List<Long> findActiveRepositories(long installationId) {
        return jdbc.sql("select id from github_repository where installation_id = :id and active")
                .param("id", installationId)
                .query(Long.class).list();
    }

    @Override
    public boolean savePullRequestIfNewer(PullRequest pr) {
        int written = jdbc.sql("""
                        insert into github_pull_request
                            (id, repository_id, number, title, author_login, state, draft, additions, deletions,
                             changed_files, head_sha, base_ref, opened_at, merged_at, closed_at, gh_updated_at,
                             merge_commit_sha, breaking_change)
                        values
                            (:id, :repositoryId, :number, :title, :authorLogin, :state, :draft, :additions, :deletions,
                             :changedFiles, :headSha, :baseRef, :openedAt, :mergedAt, :closedAt, :ghUpdatedAt,
                             :mergeCommitSha, :breakingChange)
                        on conflict (id) do update set
                            title         = excluded.title,
                            author_login  = excluded.author_login,
                            state         = excluded.state,
                            draft         = excluded.draft,
                            additions     = coalesce(excluded.additions, github_pull_request.additions),
                            deletions     = coalesce(excluded.deletions, github_pull_request.deletions),
                            changed_files = coalesce(excluded.changed_files, github_pull_request.changed_files),
                            head_sha      = excluded.head_sha,
                            base_ref      = excluded.base_ref,
                            merged_at     = excluded.merged_at,
                            closed_at     = excluded.closed_at,
                            gh_updated_at = excluded.gh_updated_at,
                            merge_commit_sha = excluded.merge_commit_sha,
                            breaking_change  = excluded.breaking_change,
                            updated_at    = now()
                        where github_pull_request.gh_updated_at <= excluded.gh_updated_at
                        """)
                .param("id", pr.id())
                .param("repositoryId", pr.repositoryId())
                .param("number", pr.number())
                .param("title", pr.title())
                .param("authorLogin", pr.authorLogin(), Types.VARCHAR)
                .param("state", pr.state().name())
                .param("draft", pr.draft())
                .param("additions", pr.additions(), Types.INTEGER)
                .param("deletions", pr.deletions(), Types.INTEGER)
                .param("changedFiles", pr.changedFiles(), Types.INTEGER)
                .param("headSha", pr.headSha(), Types.VARCHAR)
                .param("baseRef", pr.baseRef(), Types.VARCHAR)
                .param("openedAt", utc(pr.openedAt()))
                .param("mergedAt", utc(pr.mergedAt()), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("closedAt", utc(pr.closedAt()), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("ghUpdatedAt", utc(pr.gitHubUpdatedAt()))
                .param("mergeCommitSha", pr.mergeCommitSha(), Types.VARCHAR)
                .param("breakingChange", pr.breakingChange())
                .update();
        return written == 1;
    }

    @Override
    public void recordReadyForReview(long pullRequestId, Instant at) {
        // least() ignores nulls, so this also sets the first value.
        jdbc.sql("""
                        update github_pull_request
                        set ready_for_review_at = least(ready_for_review_at, :at), updated_at = now()
                        where id = :id
                        """)
                .param("at", utc(at))
                .param("id", pullRequestId)
                .update();
    }

    @Override
    public void saveReview(PullRequestReview review) {
        jdbc.sql("""
                        insert into github_pull_request_review
                            (id, pull_request_id, reviewer_login, reviewer_is_bot, state, submitted_at)
                        values (:id, :pullRequestId, :reviewerLogin, :reviewerIsBot, :state, :submittedAt)
                        on conflict (id) do update set
                            reviewer_login  = excluded.reviewer_login,
                            reviewer_is_bot = excluded.reviewer_is_bot,
                            state           = excluded.state,
                            updated_at      = now()
                        where github_pull_request_review.state <> 'DISMISSED'
                        """)
                .param("id", review.id())
                .param("pullRequestId", review.pullRequestId())
                .param("reviewerLogin", review.reviewerLogin(), Types.VARCHAR)
                .param("reviewerIsBot", review.reviewerIsBot())
                .param("state", review.state().name())
                .param("submittedAt", utc(review.submittedAt()))
                .update();
    }

    @Override
    public Optional<Installation> findInstallation(long id) {
        return installations.findById(id).map(e ->
                new Installation(e.getId(), e.getAccountId(), e.getAccountLogin(), e.getAccountType()));
    }

    @Override
    public Optional<Repository> findRepository(long id) {
        return repositories.findById(id).map(e -> new Repository(e.getId(),
                e.getInstallationId() == null ? 0 : e.getInstallationId(),
                e.getOwner(), e.getName(), e.isPrivate(), e.getDefaultBranch()));
    }

    @Override
    public Optional<PullRequest> findPullRequest(long repositoryId, int number) {
        return pullRequests.findByRepositoryIdAndNumber(repositoryId, number).map(e -> new PullRequest(
                e.getId(), e.getRepositoryId(), e.getNumber(), e.getTitle(), e.getAuthorLogin(), e.getState(),
                e.isDraft(), e.getAdditions(), e.getDeletions(), e.getChangedFiles(), e.getHeadSha(),
                e.getBaseRef(), e.getOpenedAt(), e.getMergedAt(), e.getClosedAt(), e.getGitHubUpdatedAt(),
                e.getMergeCommitSha(), e.isBreakingChange()));
    }

    @Override
    public boolean saveIssueIfNewer(Issue issue) {
        return saveIssue(issue, true);
    }

    @Override
    public boolean saveCommentedIssueIfNewer(Issue issue) {
        return saveIssue(issue, false);
    }

    private boolean saveIssue(Issue issue, boolean replaceOnTie) {
        return jdbc.sql("""
                        insert into github_issue
                            (id, repository_id, number, author_login, author_is_bot, state, state_reason, opened_at,
                             closed_at, first_response_at, gh_updated_at)
                        values
                            (:id, :repositoryId, :number, :authorLogin, :authorIsBot, :state, :stateReason, :openedAt,
                             :closedAt, :firstResponseAt, :ghUpdatedAt)
                        on conflict (id) do update set
                            repository_id     = excluded.repository_id,
                            number            = excluded.number,
                            author_login      = excluded.author_login,
                            author_is_bot     = excluded.author_is_bot,
                            state             = excluded.state,
                            state_reason      = excluded.state_reason,
                            closed_at         = excluded.closed_at,
                            first_response_at = least(github_issue.first_response_at, excluded.first_response_at),
                            gh_updated_at     = excluded.gh_updated_at,
                            updated_at        = now()
                        where github_issue.deleted_at is null
                          and (github_issue.gh_updated_at < excluded.gh_updated_at
                            or :replaceOnTie and github_issue.gh_updated_at = excluded.gh_updated_at)
                        """)
                .param("replaceOnTie", replaceOnTie)
                .param("id", issue.id())
                .param("repositoryId", issue.repositoryId())
                .param("number", issue.number())
                .param("authorLogin", issue.authorLogin(), Types.VARCHAR)
                .param("authorIsBot", issue.authorIsBot())
                .param("state", issue.state().name())
                .param("stateReason", issue.stateReason(), Types.VARCHAR)
                .param("openedAt", utc(issue.openedAt()))
                .param("closedAt", utc(issue.closedAt()), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("firstResponseAt", utc(issue.firstResponseAt()), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("ghUpdatedAt", utc(issue.gitHubUpdatedAt()))
                .update() == 1;
    }

    @Override
    public void recordIssueResponse(long issueId, Instant at) {
        // least() ignores nulls, so a first response is recorded and an earlier one is kept.
        jdbc.sql("""
                        update github_issue set first_response_at = least(first_response_at, :at), updated_at = now()
                        where id = :id
                        """)
                .param("id", issueId)
                .param("at", utc(at))
                .update();
    }

    @Override
    public void markIssueDeleted(long issueId, Instant at) {
        jdbc.sql("update github_issue set deleted_at = coalesce(deleted_at, :at), updated_at = now() where id = :id")
                .param("id", issueId)
                .param("at", utc(at))
                .update();
    }

    private static OffsetDateTime utc(Instant instant) {
        return instant == null ? null : instant.atOffset(ZoneOffset.UTC);
    }
}
