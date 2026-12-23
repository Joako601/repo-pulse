package com.joako601.repopulse.github.adapters.persistence;

import com.joako601.repopulse.github.application.HistoryKind;
import com.joako601.repopulse.github.application.HistorySyncStore;
import com.joako601.repopulse.shared.RepositoryRef;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Collection;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcHistorySyncStore implements HistorySyncStore {

    private static final int MAX_ERROR_LENGTH = 1000;

    private final JdbcClient jdbc;

    JdbcHistorySyncStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public int enqueueNewRepositories(Instant now, Instant since) {
        return jdbc.sql("""
                        insert into github_history_sync
                            (repository_id, kind, data_since, since, pass_started_at, next_run_at)
                        select r.id, k.kind, :since, :since, :now, :now
                        from github_repository r
                        cross join unnest(array[:kinds]::varchar[]) as k (kind)
                        where r.active and r.installation_id is not null
                        on conflict (repository_id, kind) do nothing
                        """)
                .param("kinds", Arrays.stream(HistoryKind.values()).map(HistoryKind::name).toList())
                .param("now", utc(now))
                .param("since", utc(since))
                .update();
    }

    @Override
    public Optional<Task> claimNext(Instant now, Instant leaseUntil) {
        // MATERIALIZED picks the row once. As a subquery in FROM, PostgreSQL may run it again for each row
        // of the table, and SKIP LOCKED then returns a different one each time: several would be claimed.
        return jdbc.sql("""
                        with due as materialized (
                            select h.repository_id, h.kind, r.owner, r.name, r.installation_id
                            from github_history_sync h
                            join github_repository r on r.id = h.repository_id
                            join github_installation i on i.id = r.installation_id
                            where h.next_run_at <= :now
                              and (h.locked_until is null or h.locked_until <= :now)
                              and r.active
                              and i.suspended_at is null
                              and i.deleted_at is null
                            order by h.next_run_at, h.repository_id, h.kind desc -- pull requests first
                            limit 1
                            for update of h skip locked
                        )
                        update github_history_sync s
                        set locked_until    = :leaseUntil,
                            pass_started_at = case when s.cursor is null then :now else s.pass_started_at end,
                            updated_at      = now()
                        from due
                        where s.repository_id = due.repository_id and s.kind = due.kind
                        returning s.*, due.owner, due.name, due.installation_id
                        """)
                .param("now", utc(now))
                .param("leaseUntil", utc(leaseUntil))
                .query((rs, row) -> new Task(
                        rs.getLong("repository_id"),
                        HistoryKind.valueOf(rs.getString("kind")),
                        new RepositoryRef(rs.getLong("installation_id"), rs.getString("owner"), rs.getString("name")),
                        instant(rs, "since"),
                        instant(rs, "pass_started_at"),
                        rs.getString("cursor"),
                        rs.getInt("attempts"),
                        instant(rs, "locked_until")))
                .optional();
    }

    @Override
    public boolean advance(Task task, String nextCursor, Instant now) {
        return jdbc.sql("""
                        update github_history_sync
                        set cursor = :cursor, next_run_at = greatest(next_run_at, :now), attempts = 0, last_error = null,
                            locked_until = null, updated_at = now()
                        where repository_id = :id and kind = :kind and locked_until = :lease
                        """)
                .param("cursor", nextCursor)
                .param("now", utc(now))
                .param("id", task.repositoryId())
                .param("kind", task.kind().name())
                .param("lease", utc(task.leaseUntil()))
                .update() == 1;
    }

    @Override
    public boolean complete(Task task, Instant now, Instant nextSince, Instant nextRunAt) {
        return jdbc.sql("""
                        update github_history_sync
                        set cursor = null, since = :nextSince, next_run_at = greatest(next_run_at, :nextRunAt), completed_at = :now,
                            attempts = 0, last_error = null, locked_until = null, updated_at = now()
                        where repository_id = :id and kind = :kind and locked_until = :lease
                        """)
                .param("nextSince", utc(nextSince))
                .param("nextRunAt", utc(nextRunAt))
                .param("now", utc(now))
                .param("id", task.repositoryId())
                .param("kind", task.kind().name())
                .param("lease", utc(task.leaseUntil()))
                .update() == 1;
    }

    @Override
    public void fail(Task task, Instant nextRunAt, boolean restartPass, String error) {
        jdbc.sql("""
                        update github_history_sync
                        set attempts = attempts + 1, next_run_at = greatest(next_run_at, :nextRunAt), last_error = :error,
                            cursor = case when :restartPass then null else cursor end,
                            locked_until = null, updated_at = now()
                        where repository_id = :id and kind = :kind and locked_until = :lease
                        """)
                .param("nextRunAt", utc(nextRunAt))
                .param("error", error.length() <= MAX_ERROR_LENGTH ? error : error.substring(0, MAX_ERROR_LENGTH))
                .param("restartPass", restartPass)
                .param("id", task.repositoryId())
                .param("kind", task.kind().name())
                .param("lease", utc(task.leaseUntil()))
                .update();
    }

    @Override
    public void postpone(Task task, Instant until) {
        jdbc.sql("""
                        update github_history_sync
                        set next_run_at = greatest(next_run_at, :until), updated_at = now(),
                            locked_until = case when locked_until = :lease and repository_id = :id and kind = :kind
                                                then null else locked_until end
                        where repository_id in (select id from github_repository where installation_id = :installationId)
                        """)
                .param("until", utc(until))
                .param("id", task.repositoryId())
                .param("kind", task.kind().name())
                .param("lease", utc(task.leaseUntil()))
                .param("installationId", task.repository().installationId())
                .update();
    }

    @Override
    public void reset(Collection<Long> repositoryIds) {
        if (repositoryIds.isEmpty()) {
            return;
        }
        jdbc.sql("delete from github_history_sync where repository_id in (:ids)")
                .param("ids", repositoryIds)
                .update();
    }

    @Override
    public void resetInstallation(long installationId) {
        jdbc.sql("""
                        delete from github_history_sync
                        where repository_id in (select id from github_repository where installation_id = :id)
                        """)
                .param("id", installationId)
                .update();
    }

    private static OffsetDateTime utc(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        return rs.getObject(column, OffsetDateTime.class).toInstant();
    }
}
