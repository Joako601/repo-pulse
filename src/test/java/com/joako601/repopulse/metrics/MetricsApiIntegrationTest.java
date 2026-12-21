package com.joako601.repopulse.metrics;

import static com.joako601.repopulse.support.GitHubPayloads.INSTALLATION_ID;
import static com.joako601.repopulse.support.GitHubPayloads.REPOSITORY_ID;
import static org.assertj.core.api.Assertions.assertThat;

import com.joako601.repopulse.github.application.CatalogStore;
import com.joako601.repopulse.github.domain.Installation;
import com.joako601.repopulse.github.domain.PullRequest;
import com.joako601.repopulse.github.domain.PullRequestReview;
import com.joako601.repopulse.github.domain.PullRequestState;
import com.joako601.repopulse.github.domain.Repository;
import com.joako601.repopulse.github.domain.ReviewState;
import com.joako601.repopulse.support.IntegrationTest;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

class MetricsApiIntegrationTest extends IntegrationTest {

    private static final String METRICS = "/api/v1/repositories/octo-org/hello-world/metrics/pull-requests";
    private static final String NOVEMBER = "?from=2026-11-01&to=2026-12-01";

    @Autowired
    CatalogStore catalog;

    @BeforeEach
    void storeHistory() {
        catalog.saveInstallation(Installation.idOnly(INSTALLATION_ID));
        catalog.saveRepository(new Repository(REPOSITORY_ID, INSTALLATION_ID, "octo-org", "hello-world", true, "main"));
        // Merged after 10 h, reviewed after 4 h
        store(1, "2026-11-02T10:00:00Z", "2026-11-02T20:00:00Z", null, 30);
        catalog.saveReview(new PullRequestReview(900, 1, "hubot", false, ReviewState.APPROVED, Instant.parse("2026-11-02T14:00:00Z")));
        // Opened before the period and merged in it after 20 days, without review
        store(2, "2026-10-20T00:00:00Z", "2026-11-09T00:00:00Z", null, 2000);
        store(3, "2026-11-20T00:00:00Z", null, "2026-11-21T00:00:00Z", 1);
        store(4, "2026-11-25T00:00:00Z", null, null, 1);
        store(5, "2026-12-01T00:00:00Z", null, null, 1); // right after the period
    }

    @Test
    void summarizesThePeriod() {
        importedSince("2026-10-01T00:00:00Z");

        assertThat(get(METRICS + NOVEMBER)).hasStatusOk().bodyJson().isStrictlyEqualTo("""
                {
                  "repository": "octo-org/hello-world", "from": "2026-11-01", "to": "2026-12-01",
                  "historyComplete": true, "dataSince": "2026-10-01T00:00:00Z", "openNow": 2,
                  "metrics": {
                    "opened": 3, "merged": 2, "closedWithoutMerge": 1, "mergedWithoutReview": 1,
                    "timeToMerge": {"pullRequests": 2, "medianHours": 245.0, "p75Hours": 362.5, "p90Hours": 433.0},
                    "timeToFirstReview": {"pullRequests": 1, "medianHours": 4.0, "p75Hours": 4.0, "p90Hours": 4.0},
                    "mergedBySize": {"XS": 0, "S": 1, "M": 0, "L": 0, "XL": 1}
                  }
                }""");
    }

    @Test
    void trendPartsAddUpToTheSummary() {
        var trend = get(METRICS + "/trend" + NOVEMBER + "&interval=month");
        assertThat(trend).hasStatusOk().bodyJson().extractingPath("$.parts.length()").isEqualTo(1);
        assertThat(trend).bodyJson().extractingPath("$.parts[0].metrics.merged").isEqualTo(2);

        var weekly = get(METRICS + "/trend" + NOVEMBER);
        assertThat(weekly).bodyJson().extractingPath("$.interval").isEqualTo("WEEK");
        // Sunday the 1st, then weeks from Monday
        assertThat(weekly).bodyJson().extractingPath("$.parts[*].from").isEqualTo(
                List.of("2026-11-01", "2026-11-02", "2026-11-09", "2026-11-16", "2026-11-23", "2026-11-30"));
        assertThat(weekly).bodyJson().extractingPath("$.parts[*].metrics.opened").isEqualTo(List.of(0, 1, 0, 1, 1, 0));
        assertThat(weekly).bodyJson().extractingPath("$.parts[*].metrics.merged").isEqualTo(List.of(0, 1, 1, 0, 0, 0));
    }

    @Test
    void saysWhenTheHistoryDoesNotCoverThePeriod() {
        assertThat(get(METRICS + NOVEMBER)).bodyJson().extractingPath("$.historyComplete").isEqualTo(false);

        importedSince("2026-11-15T00:00:00Z");
        assertThat(get(METRICS + NOVEMBER)).bodyJson().extractingPath("$.historyComplete").isEqualTo(false);
    }

    @Test
    void listsAccessibleRepositories() {
        catalog.saveRepository(new Repository(2002, INSTALLATION_ID, "octo-org", "removed", false, "main"));
        catalog.deactivateRepositories(List.of(2002L));
        importedSince("2026-10-01T00:00:00Z");

        assertThat(get("/api/v1/repositories")).hasStatusOk().bodyJson().isStrictlyEqualTo("""
                [{"fullName": "octo-org/hello-world", "private": true, "importStatus": "COMPLETE",
                  "dataSince": "2026-10-01T00:00:00Z", "lastSyncedAt": "2026-12-01T00:00:00Z"}]""");
        assertThat(get("/api/v1/repositories/octo-org/removed/metrics/pull-requests")).hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void requiresAValidApiKey() {
        for (String path : List.of("/api/v1/repositories", METRICS, METRICS + "/trend", "/api/unknown")) {
            assertThat(mvc.get().uri(path)).hasStatus(HttpStatus.UNAUTHORIZED);
            assertThat(get(path, "Bearer wrong-key")).hasStatus(HttpStatus.UNAUTHORIZED)
                    .hasContentType(MediaType.APPLICATION_PROBLEM_JSON)
                    .hasHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
            assertThat(get(path, "Basic dGVzdDp0ZXN0LWFwaS1rZXk=")).hasStatus(HttpStatus.UNAUTHORIZED);
        }
    }

    @Test
    void deniesPathsThatAreNotPartOfTheApi() {
        assertThat(get("/anything")).hasStatus(HttpStatus.FORBIDDEN);
    }

    @Test
    void explainsInvalidRequests() {
        assertThat(get("/api/v1/repositories/octo-org/unknown/metrics/pull-requests")).hasStatus(HttpStatus.NOT_FOUND)
                .hasContentType(MediaType.APPLICATION_PROBLEM_JSON);
        for (String query : List.of("?from=2026-12-01&to=2026-11-01", "?from=2026-11-01&to=2026-11-01",
                "?from=2024-01-01&to=2026-01-01", "?from=yesterday", "?to=1500-01-01", "?to=%2B999999999-12-31",
                "?from=-999999999-01-01")) {
            assertThat(get(METRICS + query)).as(query).hasStatus(HttpStatus.BAD_REQUEST)
                    .hasContentType(MediaType.APPLICATION_PROBLEM_JSON);
        }
        assertThat(get(METRICS + "/trend?interval=decade")).hasStatus(HttpStatus.BAD_REQUEST);
    }

    private MvcTestResult get(String uri) {
        return get(uri, "Bearer test-api-key");
    }

    private MvcTestResult get(String uri, String authorization) {
        return mvc.get().uri(URI.create(uri)).header(HttpHeaders.AUTHORIZATION, authorization).exchange();
    }

    private void store(int number, String openedAt, String mergedAt, String closedAt, int additions) {
        Instant merged = mergedAt == null ? null : Instant.parse(mergedAt);
        Instant closed = closedAt == null ? merged : Instant.parse(closedAt);
        PullRequestState state = merged != null ? PullRequestState.MERGED
                : closed != null ? PullRequestState.CLOSED : PullRequestState.OPEN;
        catalog.savePullRequestIfNewer(new PullRequest(number, REPOSITORY_ID, number, "feat: change", "octocat", state,
                false, additions, 0, 1, "abc", "main", Instant.parse(openedAt), merged, closed, Instant.parse(openedAt),
                null, false));
    }

    private void importedSince(String dataSince) {
        jdbc.sql("""
                        insert into github_history_sync
                            (repository_id, kind, data_since, since, pass_started_at, next_run_at, completed_at)
                        values (:id, 'PULL_REQUESTS', :since::timestamptz, now(), now(), now(), '2026-12-01T00:00:00Z')
                        """)
                .param("id", REPOSITORY_ID).param("since", dataSince).update();
    }
}
