package com.joako601.repopulse.github;

import static org.assertj.core.api.Assertions.assertThat;

import com.joako601.repopulse.github.IssueCatalog.CatalogIssue;
import com.joako601.repopulse.github.PullRequestCatalog.ImportStatus;
import com.joako601.repopulse.github.PullRequestCatalog.CatalogRepository;
import com.joako601.repopulse.github.application.CatalogStore;
import com.joako601.repopulse.github.domain.Installation;
import com.joako601.repopulse.github.domain.Issue;
import com.joako601.repopulse.github.domain.IssueState;
import com.joako601.repopulse.github.domain.Repository;
import com.joako601.repopulse.support.IntegrationTest;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class IssueCatalogIntegrationTest extends IntegrationTest {

    private static final long REPO = 1001;
    private static final long OTHER_REPO = 2002;
    private static final Instant FROM = Instant.parse("2026-12-01T00:00:00Z");
    private static final Instant TO = Instant.parse("2026-12-08T00:00:00Z");

    @Autowired
    IssueCatalog issues;

    @Autowired
    PullRequestCatalog pullRequests;

    @Autowired
    CatalogStore store;

    @BeforeEach
    void repositories() {
        store.saveInstallation(Installation.idOnly(4242));
        store.saveRepository(new Repository(REPO, 4242, "octo-org", "hello-world", false, "main"));
        store.saveRepository(new Repository(OTHER_REPO, 4242, "octo-org", "other", false, "main"));
    }

    @Test
    void findsIssuesOpenedInThePeriodWhetherOpenOrNot() {
        save(1, REPO, false, IssueState.OPEN, "2026-11-30T23:59:59Z", null, null);   // before
        save(2, REPO, false, IssueState.CLOSED, "2026-12-01T00:00:00Z", "2026-12-02T00:00:00Z", "2026-12-01T05:00:00Z");
        save(3, REPO, false, IssueState.OPEN, "2026-12-07T23:59:59Z", null, null);
        save(4, REPO, false, IssueState.OPEN, "2026-12-08T00:00:00Z", null, null);   // to is exclusive
        save(5, REPO, true, IssueState.OPEN, "2026-12-03T00:00:00Z", null, null);    // opened by a bot
        save(6, OTHER_REPO, false, IssueState.OPEN, "2026-12-03T00:00:00Z", null, null);

        assertThat(issues.findIssuesOpenedIn(REPO, FROM, TO)).containsExactly(
                new CatalogIssue(2, Instant.parse("2026-12-01T00:00:00Z"), Instant.parse("2026-12-02T00:00:00Z"),
                        Instant.parse("2026-12-01T05:00:00Z")),
                new CatalogIssue(3, Instant.parse("2026-12-07T23:59:59Z"), null, null));
    }

    @Test
    void findsOpenIssuesNotOpenedByBots() {
        save(1, REPO, false, IssueState.OPEN, "2026-10-01T00:00:00Z", null, "2026-10-02T00:00:00Z");
        save(2, REPO, false, IssueState.CLOSED, "2026-10-01T00:00:00Z", "2026-10-03T00:00:00Z", null);
        save(3, REPO, true, IssueState.OPEN, "2026-10-01T00:00:00Z", null, null);
        save(4, OTHER_REPO, false, IssueState.OPEN, "2026-10-01T00:00:00Z", null, null);
        save(5, REPO, false, IssueState.OPEN, "2026-09-01T00:00:00Z", null, null);

        assertThat(issues.findOpenIssues(REPO)).extracting(CatalogIssue::number).containsExactly(5, 1);
        assertThat(issues.findOpenIssues(REPO).getLast().firstResponseAt())
                .isEqualTo(Instant.parse("2026-10-02T00:00:00Z"));
    }

    @Test
    void findsNothingForARepositoryWithoutIssues() {
        assertThat(issues.findIssuesOpenedIn(REPO, FROM, TO)).isEmpty();
        assertThat(issues.findOpenIssues(REPO)).isEmpty();
    }

    @Test
    void savingReportsWhetherTheStoredIssueWasOlder() {
        Instant opened = Instant.parse("2026-12-01T10:00:00Z");
        Instant later = Instant.parse("2026-12-02T10:00:00Z");

        assertThat(store.saveIssueIfNewer(issue(1, REPO, IssueState.CLOSED, opened, later))).isTrue();
        assertThat(store.saveIssueIfNewer(issue(1, REPO, IssueState.OPEN, opened, opened))).isFalse();
        assertThat(store.saveIssueIfNewer(issue(1, REPO, IssueState.CLOSED, opened, later))).as("same time").isTrue();
        assertThat(issues.findOpenIssues(REPO)).isEmpty();
    }

    @Test
    void importStatusOfIssuesAndPullRequestsAreSeparate() {
        addImport("PULL_REQUESTS", 0, "2026-12-01T00:00:00Z");
        assertThat(issues.importStatus(REPO)).as("not scheduled yet").isEqualTo(ImportStatus.IMPORTING);

        addImport("ISSUES", 0, null);
        assertThat(issues.importStatus(REPO)).isEqualTo(ImportStatus.IMPORTING);
        assertPullRequestImport(ImportStatus.COMPLETE);

        jdbc.sql("update github_history_sync set attempts = 1 where kind = 'ISSUES'").update();
        assertThat(issues.importStatus(REPO)).isEqualTo(ImportStatus.FAILING);
        assertPullRequestImport(ImportStatus.COMPLETE);

        jdbc.sql("""
                update github_history_sync
                set completed_at = case kind when 'ISSUES' then now() end, attempts = case kind when 'ISSUES' then 0 else 1 end
                """).update();
        assertThat(issues.importStatus(REPO)).isEqualTo(ImportStatus.COMPLETE);
        assertThat(issues.importStatus(OTHER_REPO)).isEqualTo(ImportStatus.IMPORTING);
        assertPullRequestImport(ImportStatus.FAILING);
    }

    /** By every way to read it; none may return the repository twice because it has two imports. */
    private void assertPullRequestImport(ImportStatus status) {
        Instant dataSince = Instant.parse("2026-01-01T00:00:00Z"); // that of the issues is a different one
        assertThat(pullRequests.repositories()).extracting(CatalogRepository::id).containsExactly(REPO, OTHER_REPO);
        assertThat(pullRequests.repositories().getFirst()).satisfies(repository -> {
            assertThat(repository.importStatus()).isEqualTo(status);
            assertThat(repository.dataSince()).isEqualTo(dataSince);
        });
        assertThat(pullRequests.findRepository(REPO)).contains(pullRequests.repositories().getFirst());
        assertThat(pullRequests.findRepository("octo-org", "hello-world")).contains(pullRequests.repositories().getFirst());
    }

    private void addImport(String kind, int attempts, String completedAt) {
        jdbc.sql("""
                        insert into github_history_sync
                            (repository_id, kind, data_since, since, pass_started_at, next_run_at, attempts, completed_at)
                        values (:id, :kind, :dataSince::timestamptz, now(), now(), now(), :attempts, :completedAt::timestamptz)
                        """)
                .param("id", REPO).param("kind", kind).param("attempts", attempts).param("completedAt", completedAt)
                .param("dataSince", "ISSUES".equals(kind) ? "2026-06-01T00:00:00Z" : "2026-01-01T00:00:00Z")
                .update();
    }

    private void save(int number, long repositoryId, boolean authorIsBot, IssueState state, String openedAt,
            String closedAt, String firstResponseAt) {
        Instant opened = Instant.parse(openedAt);
        store.saveIssueIfNewer(new Issue(repositoryId * 1000 + number, repositoryId, number, "octocat", authorIsBot,
                state, null, opened, closedAt == null ? null : Instant.parse(closedAt), null, opened));
        if (firstResponseAt != null) {
            store.recordIssueResponse(repositoryId * 1000 + number, Instant.parse(firstResponseAt));
        }
    }

    private static Issue issue(int number, long repositoryId, IssueState state, Instant opened, Instant updated) {
        return new Issue(repositoryId * 1000 + number, repositoryId, number, "octocat", false, state, null, opened,
                null, null, updated);
    }
}
