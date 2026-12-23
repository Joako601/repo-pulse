package com.joako601.repopulse.changelog.adapters.persistence;

import com.joako601.repopulse.changelog.application.DraftStore;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcDraftStore implements DraftStore {

    private static final int MAX_ERROR_LENGTH = 1000;

    private final JdbcClient jdbc;

    JdbcDraftStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void requestUpdate(long repositoryId, Instant now, Instant dueAt) {
        // least() ignores nulls, and keeps a busy repository from putting its update off forever.
        jdbc.sql("""
                        insert into changelog_draft (repository_id, requested_at, next_run_at)
                        values (:id, :now, :dueAt)
                        on conflict (repository_id) do update set
                            requested_at = excluded.requested_at,
                            next_run_at  = least(changelog_draft.next_run_at, excluded.next_run_at),
                            updated_at   = now()
                        """)
                .param("id", repositoryId)
                .param("now", utc(now))
                .param("dueAt", utc(dueAt))
                .update();
    }

    @Override
    public Optional<Task> claimNext(Instant now, Instant leaseUntil) {
        // MATERIALIZED picks the row once. As a subquery in FROM, PostgreSQL may run it again for each row
        // of the table, and SKIP LOCKED then returns a different one each time: several would be claimed.
        return jdbc.sql("""
                        with due as materialized (
                            select repository_id
                            from changelog_draft
                            where next_run_at <= :now and (locked_until is null or locked_until <= :now)
                            order by next_run_at, repository_id
                            limit 1
                            for update skip locked
                        )
                        update changelog_draft d
                        set locked_until = :leaseUntil, updated_at = now()
                        from due
                        where d.repository_id = due.repository_id
                        returning d.*
                        """)
                .param("now", utc(now))
                .param("leaseUntil", utc(leaseUntil))
                .query((rs, row) -> new Task(
                        rs.getLong("repository_id"),
                        rs.getObject("release_id", Long.class),
                        instant(rs, "requested_at"),
                        rs.getInt("attempts"),
                        instant(rs, "locked_until")))
                .optional();
    }

    @Override
    public void complete(Task task, Long releaseId) {
        jdbc.sql("""
                        update changelog_draft
                        set release_id = :releaseId, attempts = 0, last_error = null, locked_until = null,
                            next_run_at = case when requested_at = :requestedAt then null else next_run_at end,
                            updated_at = now()
                        where repository_id = :id and locked_until = :lease
                        """)
                .param("releaseId", releaseId, Types.BIGINT)
                .param("requestedAt", utc(task.requestedAt()))
                .param("id", task.repositoryId())
                .param("lease", utc(task.leaseUntil()))
                .update();
    }

    @Override
    public void postpone(Task task, Instant until) {
        jdbc.sql("""
                        update changelog_draft
                        set next_run_at = :until, locked_until = null, updated_at = now()
                        where repository_id = :id and locked_until = :lease
                        """)
                .param("until", utc(until))
                .param("id", task.repositoryId())
                .param("lease", utc(task.leaseUntil()))
                .update();
    }

    @Override
    public void fail(Task task, Instant nextRunAt, String error) {
        jdbc.sql("""
                        update changelog_draft
                        set attempts = attempts + 1, next_run_at = :nextRunAt, last_error = :error,
                            locked_until = null, updated_at = now()
                        where repository_id = :id and locked_until = :lease
                        """)
                .param("nextRunAt", utc(nextRunAt))
                .param("error", error.length() <= MAX_ERROR_LENGTH ? error : error.substring(0, MAX_ERROR_LENGTH))
                .param("id", task.repositoryId())
                .param("lease", utc(task.leaseUntil()))
                .update();
    }

    private static OffsetDateTime utc(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        return rs.getObject(column, OffsetDateTime.class).toInstant();
    }
}
