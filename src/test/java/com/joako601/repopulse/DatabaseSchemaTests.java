package com.joako601.repopulse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.joako601.repopulse.support.IntegrationTest;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;

/**
 * The context only starts if Hibernate's {@code ddl-auto=validate} accepts the Flyway schema;
 * these assertions make the migration state explicit.
 */
class DatabaseSchemaTests extends IntegrationTest {

    @Autowired
    Flyway flyway;

    @Test
    void appliesAllMigrations() {
        assertThat(Arrays.stream(flyway.info().applied()).map(MigrationInfo::getVersion).map(Object::toString))
                .containsExactly("1", "2", "3", "4", "5", "6", "7", "8", "9", "10");
        assertThat(flyway.info().pending()).isEmpty();
    }

    @Test
    void existingImportsKeepTheirProgressAsPullRequestImports() {
        try {
            upgradeTo("9");
            jdbc.sql("""
                    insert into upgrade.github_repository (id, owner, name, full_name, private)
                    values (1, 'octo-org', 'done', 'octo-org/done', false), (2, 'octo-org', 'half', 'octo-org/half', false)
                    """).update();
            jdbc.sql("""
                    insert into upgrade.github_history_sync
                        (repository_id, data_since, since, pass_started_at, cursor, attempts, next_run_at, completed_at)
                    values (1, '2026-01-01Z', '2026-11-01Z', '2026-11-02Z', null, 0, '2026-11-03Z', '2026-11-02Z'),
                           (2, '2026-01-01Z', '2026-01-01Z', '2026-11-02Z', 'PAGE-7', 3, '2026-11-03Z', null)
                    """).update();
            var before = progress();

            upgradeTo("latest");

            assertThat(progress()).hasSize(2).isEqualTo(before);
            assertThat(jdbc.sql("select kind from upgrade.github_history_sync").query(String.class).list())
                    .containsExactly("PULL_REQUESTS", "PULL_REQUESTS");
            // There is room for the import of the issues, but not for a second one of the pull requests.
            assertThat(insertImport("ISSUES")).isOne();
            assertThatThrownBy(() -> insertImport("PULL_REQUESTS")).isInstanceOf(DuplicateKeyException.class);
        } finally {
            jdbc.sql("drop schema if exists upgrade cascade").update();
        }
    }

    /** Migrates a schema of its own, next to the one the application uses. */
    private void upgradeTo(String version) {
        Flyway.configure()
                .dataSource(flyway.getConfiguration().getDataSource())
                .locations(flyway.getConfiguration().getLocations())
                .schemas("upgrade")
                .target(version)
                .load()
                .migrate();
    }

    private List<Map<String, Object>> progress() {
        return jdbc.sql("""
                select repository_id, data_since, since, pass_started_at, cursor, attempts, next_run_at, completed_at,
                       created_at, updated_at
                from upgrade.github_history_sync order by repository_id
                """).query().listOfRows();
    }

    private int insertImport(String kind) {
        return jdbc.sql("""
                insert into upgrade.github_history_sync (repository_id, kind, data_since, since, pass_started_at, next_run_at)
                values (1, :kind, now(), now(), now(), now())
                """).param("kind", kind).update();
    }

    @Test
    void createsExpectedTables() {
        var tables = jdbc.sql("""
                        select table_name from information_schema.tables
                        where table_schema = 'public' and table_name <> 'flyway_schema_history'
                        """)
                .query(String.class)
                .list();

        assertThat(tables).containsExactlyInAnyOrder(
                "webhook_inbox", "github_installation", "github_repository", "github_pull_request",
                "github_pull_request_review", "github_issue", "github_history_sync", "changelog_draft",
                "event_publication");
    }
}
