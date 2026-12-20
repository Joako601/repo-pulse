package com.joako601.repopulse;

import static org.assertj.core.api.Assertions.assertThat;

import com.joako601.repopulse.support.IntegrationTest;
import java.util.Arrays;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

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
                .containsExactly("1", "2", "3", "4", "5", "6", "7", "8");
        assertThat(flyway.info().pending()).isEmpty();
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
                "github_pull_request_review", "github_history_sync", "changelog_draft",
                "event_publication");
    }
}
