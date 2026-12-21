package com.joako601.repopulse.github.adapters.persistence;

import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.mapping;
import static java.util.stream.Collectors.toList;

import com.joako601.repopulse.github.PullRequestCatalog;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Read queries with plain SQL: they select a few columns over a range, for which entities add nothing.
 */
@Repository
class JdbcPullRequestCatalog implements PullRequestCatalog {

    private static final String REPOSITORIES = """
            select r.id, r.installation_id, r.owner, r.name, r.private, h.data_since, h.completed_at, h.attempts
            from github_repository r
            left join github_history_sync h on h.repository_id = r.id and h.kind = 'PULL_REQUESTS'
            where r.active and r.installation_id is not null
            """;

    /** One condition per index, rather than a single range that none of them could serve. */
    private static final String ACTIVE_IN_PERIOD = """
            p.repository_id = :repositoryId
              and (p.opened_at >= :from and p.opened_at < :to
                or p.merged_at >= :from and p.merged_at < :to
                or p.closed_at >= :from and p.closed_at < :to)
            """;

    private final JdbcClient jdbc;

    JdbcPullRequestCatalog(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<CatalogRepository> repositories() {
        return jdbc.sql(REPOSITORIES + " order by lower(r.full_name)")
                .query(JdbcPullRequestCatalog::toRepository).list();
    }

    @Override
    public Optional<CatalogRepository> findRepository(String owner, String name) {
        return jdbc.sql(REPOSITORIES + " and lower(r.full_name) = lower(:fullName)")
                .param("fullName", owner + "/" + name)
                .query(JdbcPullRequestCatalog::toRepository).optional();
    }

    @Override
    public Optional<CatalogRepository> findRepository(long id) {
        return jdbc.sql(REPOSITORIES + " and r.id = :id")
                .param("id", id)
                .query(JdbcPullRequestCatalog::toRepository).optional();
    }

    @Override
    // Both queries must see the same data, even while an import is writing.
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<CatalogPullRequest> findPullRequestsActiveIn(long repositoryId, Instant from, Instant to) {
        Map<Long, List<CatalogReview>> reviews = jdbc.sql("""
                        select v.pull_request_id, v.reviewer_login, v.reviewer_is_bot, v.submitted_at
                        from github_pull_request_review v
                        join github_pull_request p on p.id = v.pull_request_id
                        where %s
                        order by v.submitted_at
                        """.formatted(ACTIVE_IN_PERIOD))
                .param("repositoryId", repositoryId).param("from", utc(from)).param("to", utc(to))
                .query((rs, row) -> Map.entry(rs.getLong("pull_request_id"), new CatalogReview(
                        rs.getString("reviewer_login"), rs.getBoolean("reviewer_is_bot"), instant(rs, "submitted_at"))))
                .list().stream()
                .collect(groupingBy(Map.Entry::getKey, mapping(Map.Entry::getValue, toList())));
        return jdbc.sql("""
                        select p.id, p.number, p.author_login, p.opened_at, p.ready_for_review_at, p.merged_at,
                               p.closed_at, p.additions, p.deletions
                        from github_pull_request p
                        where %s
                        order by p.number
                        """.formatted(ACTIVE_IN_PERIOD))
                .param("repositoryId", repositoryId).param("from", utc(from)).param("to", utc(to))
                .query((rs, row) -> new CatalogPullRequest(
                        rs.getInt("number"),
                        rs.getString("author_login"),
                        instant(rs, "opened_at"),
                        instant(rs, "ready_for_review_at"),
                        instant(rs, "merged_at"),
                        instant(rs, "closed_at"),
                        rs.getObject("additions", Integer.class),
                        rs.getObject("deletions", Integer.class),
                        reviews.getOrDefault(rs.getLong("id"), List.of())))
                .list();
    }

    @Override
    public int countOpenPullRequests(long repositoryId) {
        return jdbc.sql("select count(*) from github_pull_request where repository_id = :id and state = 'OPEN'")
                .param("id", repositoryId)
                .query(Integer.class).single();
    }

    @Override
    public int countOpenPullRequestsNotUpdatedSince(long repositoryId, Instant since) {
        return jdbc.sql("""
                        select count(*) from github_pull_request
                        where repository_id = :id and state = 'OPEN' and gh_updated_at < :since
                        """)
                .param("id", repositoryId)
                .param("since", since.atOffset(ZoneOffset.UTC))
                .query(Integer.class).single();
    }

    @Override
    public List<String> findMergedTitles(long repositoryId, Instant from, Instant to) {
        return jdbc.sql("""
                        select title from github_pull_request
                        where repository_id = :id and merged_at >= :from and merged_at < :to
                        """)
                .param("id", repositoryId)
                .param("from", from.atOffset(ZoneOffset.UTC))
                .param("to", to.atOffset(ZoneOffset.UTC))
                .query(String.class).list();
    }

    @Override
    public List<CatalogMergedPullRequest> findMergedPullRequests(long repositoryId, String baseBranch) {
        return jdbc.sql("""
                        select number, title, breaking_change, merge_commit_sha
                        from github_pull_request
                        where repository_id = :repositoryId and merged_at is not null and base_ref = :baseBranch
                        order by merged_at, number
                        """)
                .param("repositoryId", repositoryId)
                .param("baseBranch", baseBranch)
                .query((rs, row) -> new CatalogMergedPullRequest(rs.getInt("number"), rs.getString("title"),
                        rs.getBoolean("breaking_change"), rs.getString("merge_commit_sha")))
                .list();
    }

    private static CatalogRepository toRepository(ResultSet rs, int row) throws SQLException {
        Instant completedAt = instant(rs, "completed_at");
        return new CatalogRepository(rs.getLong("id"), rs.getLong("installation_id"), rs.getString("owner"),
                rs.getString("name"), rs.getBoolean("private"), importStatus(rs), instant(rs, "data_since"), completedAt);
    }

    /** From the {@code completed_at} and {@code attempts} of a history import. */
    static ImportStatus importStatus(ResultSet rs) throws SQLException {
        return rs.getObject("completed_at") != null ? ImportStatus.COMPLETE
                : rs.getInt("attempts") > 0 ? ImportStatus.FAILING : ImportStatus.IMPORTING;
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static OffsetDateTime utc(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }
}
