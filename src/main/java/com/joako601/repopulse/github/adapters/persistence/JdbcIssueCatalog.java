package com.joako601.repopulse.github.adapters.persistence;

import com.joako601.repopulse.github.IssueCatalog;
import com.joako601.repopulse.github.PullRequestCatalog.ImportStatus;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcIssueCatalog implements IssueCatalog {

    private static final String COLUMNS = "select number, opened_at, closed_at, first_response_at from github_issue";

    private final JdbcClient jdbc;

    JdbcIssueCatalog(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public ImportStatus importStatus(long repositoryId) {
        return jdbc.sql("""
                        select completed_at, attempts from github_history_sync
                        where repository_id = :id and kind = 'ISSUES'
                        """)
                .param("id", repositoryId)
                .query((rs, row) -> JdbcPullRequestCatalog.importStatus(rs))
                .optional()
                .orElse(ImportStatus.IMPORTING); // not scheduled yet
    }

    @Override
    public List<CatalogIssue> findIssuesOpenedIn(long repositoryId, Instant from, Instant to) {
        return jdbc.sql(COLUMNS + """
                         where repository_id = :id and deleted_at is null and not author_is_bot and opened_at >= :from and opened_at < :to
                         order by opened_at
                        """)
                .param("id", repositoryId)
                .param("from", from.atOffset(ZoneOffset.UTC))
                .param("to", to.atOffset(ZoneOffset.UTC))
                .query(JdbcIssueCatalog::toIssue).list();
    }

    @Override
    public List<CatalogIssue> findOpenIssues(long repositoryId) {
        return jdbc.sql(COLUMNS + """
                         where repository_id = :id and deleted_at is null and not author_is_bot and state = 'OPEN'
                         order by opened_at
                        """)
                .param("id", repositoryId)
                .query(JdbcIssueCatalog::toIssue).list();
    }

    private static CatalogIssue toIssue(ResultSet rs, int row) throws SQLException {
        return new CatalogIssue(rs.getInt("number"), instant(rs, "opened_at"), instant(rs, "closed_at"),
                instant(rs, "first_response_at"));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }
}
