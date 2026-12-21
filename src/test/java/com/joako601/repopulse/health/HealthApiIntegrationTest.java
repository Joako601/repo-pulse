package com.joako601.repopulse.health;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.joako601.repopulse.support.GitHubPayloads.INSTALLATION_ID;
import static com.joako601.repopulse.support.GitHubPayloads.REPOSITORY_ID;
import static com.joako601.repopulse.support.GitHubStubs.REPO_PATH;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.client.MappingBuilder;
import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.http.Fault;
import com.joako601.repopulse.github.application.CatalogStore;
import com.joako601.repopulse.github.domain.Installation;
import com.joako601.repopulse.github.domain.Issue;
import com.joako601.repopulse.github.domain.IssueState;
import com.joako601.repopulse.github.domain.PullRequest;
import com.joako601.repopulse.github.domain.PullRequestReview;
import com.joako601.repopulse.github.domain.PullRequestState;
import com.joako601.repopulse.github.domain.Repository;
import com.joako601.repopulse.github.domain.ReviewState;
import com.joako601.repopulse.support.GitHubReleaseStubs;
import com.joako601.repopulse.support.GraphQlHistory;
import com.joako601.repopulse.support.IntegrationTest;
import java.io.UnsupportedEncodingException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class HealthApiIntegrationTest extends IntegrationTest {

    private static final String HEALTH = "/api/v1/repositories/octo-org/hello-world/health";
    private static final List<String> INDICATORS = List.of("TIME_TO_MERGE", "TIME_TO_FIRST_REVIEW",
            "MERGED_WITHOUT_REVIEW", "LARGE_PULL_REQUESTS", "STALE_PULL_REQUESTS", "CONVENTIONAL_TITLES",
            "UNRELEASED_CHANGES", "DEFAULT_BRANCH_CHECKS", "FAILING_PULL_REQUESTS", "DEPENDENCY_ALERTS",
            "TIME_TO_FIRST_RESPONSE", "UNANSWERED_ISSUES", "HISTORY_IMPORT");

    /** What is read from GitHub on each request, and what depends on it. */
    enum Source {
        RELEASES("Contents", Set.of("UNRELEASED_CHANGES")),
        CHECKS("Checks and Commit statuses", Set.of("DEFAULT_BRANCH_CHECKS", "FAILING_PULL_REQUESTS")),
        ALERTS("Dependabot alerts", Set.of("DEPENDENCY_ALERTS"));

        final String permission;
        final Set<String> indicators;

        Source(String permission, Set<String> indicators) {
            this.permission = permission;
            this.indicators = indicators;
        }

        MappingBuilder request() {
            return switch (this) {
                case RELEASES -> get(urlPathEqualTo(REPO_PATH + "/tags"));
                case CHECKS -> post(urlPathEqualTo("/graphql"));
                case ALERTS -> get(urlPathEqualTo(REPO_PATH + "/dependabot/alerts"));
            };
        }

        void answers(ResponseDefinitionBuilder response) {
            GITHUB.stubFor(request().willReturn(response));
        }
    }

    @Autowired
    CatalogStore catalog;

    private final Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);

    @BeforeEach
    void healthyRepository() {
        catalog.saveInstallation(Installation.idOnly(INSTALLATION_ID));
        catalog.saveRepository(new Repository(REPOSITORY_ID, INSTALLATION_ID, "octo-org", "hello-world", true, "main"));
        imported("PULL_REQUESTS");
        imported("ISSUES");
        for (int number = 1; number <= 5; number++) {
            Instant opened = daysAgo(3);
            merged(number, "feat: change " + number, opened, Duration.ofHours(10), 30);
            review(number, opened.plus(Duration.ofHours(2)));
            issue(number, opened, opened.plus(Duration.ofHours(3)));
        }
        GitHubReleaseStubs.mainBranch(GITHUB, "c2");
        GitHubReleaseStubs.tags(GITHUB, "v1.0.0", "c1");
        GitHubReleaseStubs.commits(GITHUB, "c1", "c2");
        releases(release("v1.0.0", daysAgo(10)));
        Source.CHECKS.answers(okJson(checks("SUCCESS")));
        Source.ALERTS.answers(okJson("[]"));
    }

    @Test
    void ratesAHealthyRepository() {
        JsonNode report = report();

        assertThat(report.get("repository").asString()).isEqualTo("octo-org/hello-world");
        assertThat(report.get("status").asString()).isEqualTo("GOOD");
        assertThat(Instant.parse(report.get("checkedAt").asString())).isBetween(now.minusSeconds(1), Instant.now().plusSeconds(1));
        assertThat(statuses(report).keySet()).containsExactlyElementsOf(INDICATORS);
        assertThat(statuses(report).values()).containsOnly("GOOD");
        assertThat(indicator(report, "TIME_TO_MERGE")).isEqualTo(json("""
                {"name": "TIME_TO_MERGE", "area": "PULL_REQUESTS", "status": "GOOD", "value": 10.0, "unit": "HOURS",
                 "threshold": {"warning": 48.0, "critical": 168.0, "direction": "ABOVE"}, "detail": null}"""));
        assertThat(indicator(report, "DEFAULT_BRANCH_CHECKS")).isEqualTo(json("""
                {"name": "DEFAULT_BRANCH_CHECKS", "area": "CI", "status": "GOOD", "value": null, "unit": null,
                 "threshold": null, "detail": "Passing"}"""));
        assertThat(value(report, "TIME_TO_FIRST_REVIEW")).isEqualTo(2);
        assertThat(value(report, "TIME_TO_FIRST_RESPONSE")).isEqualTo(3);
        assertThat(value(report, "CONVENTIONAL_TITLES")).isEqualTo(100);
        assertThat(value(report, "UNRELEASED_CHANGES")).isEqualTo(10);
    }

    @Test
    void ratesAnUnhealthyRepository() {
        for (int number = 11; number <= 17; number++) {
            merged(number, "Big change", daysAgo(20), Duration.ofDays(10), 5000);
        }
        for (int number = 21; number <= 25; number++) {
            open(number, daysAgo(15));
            issue(number, daysAgo(8), null);
        }
        open(26, daysAgo(13));
        releases(release("v1.0.0", daysAgo(100)));
        Source.CHECKS.answers(okJson(checks("FAILURE", "FAILURE", "SUCCESS")));
        Source.ALERTS.answers(okJson(alerts("critical", "low")));

        JsonNode report = report();

        assertThat(report.get("status").asString()).isEqualTo("CRITICAL");
        assertThat(statuses(report)).containsAllEntriesOf(Map.of("TIME_TO_MERGE", "CRITICAL",
                "MERGED_WITHOUT_REVIEW", "CRITICAL", "LARGE_PULL_REQUESTS", "CRITICAL", "STALE_PULL_REQUESTS", "CRITICAL",
                "CONVENTIONAL_TITLES", "CRITICAL", "UNRELEASED_CHANGES", "CRITICAL", "DEFAULT_BRANCH_CHECKS", "CRITICAL",
                "FAILING_PULL_REQUESTS", "WARNING", "DEPENDENCY_ALERTS", "CRITICAL", "UNANSWERED_ISSUES", "CRITICAL"));
        assertThat(value(report, "STALE_PULL_REQUESTS")).isEqualTo(5);
        assertThat(value(report, "UNANSWERED_ISSUES")).isEqualTo(5);
        assertThat(value(report, "CONVENTIONAL_TITLES")).as("rounded").isEqualTo(41.67);
        assertThat(indicator(report, "CONVENTIONAL_TITLES").get("detail").asString()).isEqualTo("5 of 12");
    }

    @Test
    void thePeriodAppliesToPastActivity() {
        var today = LocalDate.now(ZoneOffset.UTC);
        JsonNode report = json(request(HEALTH + "?from=" + today.minusDays(60) + "&to=" + today.minusDays(30)));

        assertThat(report.get("from").asString()).isEqualTo(today.minusDays(60).toString());
        assertThat(report.get("to").asString()).isEqualTo(today.minusDays(30).toString());
        assertThat(statuses(report)).containsEntry("TIME_TO_MERGE", "UNKNOWN").containsEntry("CONVENTIONAL_TITLES", "UNKNOWN")
                .containsEntry("TIME_TO_FIRST_RESPONSE", "UNKNOWN").containsEntry("UNRELEASED_CHANGES", "GOOD");
        assertThat(indicator(report, "TIME_TO_MERGE").get("detail").asString()).isEqualTo("Not enough data: 0 of at least 5");
        assertThat(report.get("status").asString()).isEqualTo("GOOD");
    }

    @Test
    void anImportInProgressHidesOnlyItsIndicators() {
        jdbc.sql("update github_history_sync set completed_at = null where kind = 'ISSUES'").update();

        JsonNode report = report();

        assertThat(report.get("status").asString()).isEqualTo("WARNING");
        assertThat(statuses(report)).containsEntry("TIME_TO_FIRST_RESPONSE", "UNKNOWN").containsEntry("UNANSWERED_ISSUES", "UNKNOWN")
                .containsEntry("HISTORY_IMPORT", "WARNING").containsEntry("TIME_TO_MERGE", "GOOD");
    }

    @Test
    void aVersionThatIsJustATagCountsFromTheDateOfItsCommit() {
        GITHUB.stubFor(get(urlPathEqualTo(REPO_PATH + "/commits/c1")).willReturn(okJson(
                "{\"commit\":{\"committer\":{\"date\":\"%s\"}}}".formatted(daysAgo(40)))));
        // The draft has the same tag, but it is not published.
        releases(release("v1.0.0", null), release("v0.9.0", daysAgo(5)));

        JsonNode unreleased = indicator(report(), "UNRELEASED_CHANGES");

        assertThat(unreleased.get("value").asDouble()).isEqualTo(40);
        assertThat(unreleased.get("status").asString()).isEqualTo("WARNING");
    }

    @Test
    void theDraftOfAPublishedVersionIsIgnored() {
        releases(release("v1.0.0", null), release("v1.0.0", daysAgo(10)));

        assertThat(value(report(), "UNRELEASED_CHANGES")).isEqualTo(10);
    }

    @Test
    void nothingToReleaseIsGoodHoweverOldTheVersionIs() {
        GitHubReleaseStubs.tags(GITHUB, "v1.0.0", "c2");
        releases(release("v1.0.0", daysAgo(300)));

        JsonNode unreleased = indicator(report(), "UNRELEASED_CHANGES");

        assertThat(unreleased.get("status").asString()).isEqualTo("GOOD");
        assertThat(unreleased.get("value").asDouble()).isZero();
        assertThat(unreleased.get("detail").asString()).contains("v1.0.0");
    }

    @Test
    void withoutVersionsUnreleasedChangesAreUnknown() {
        GitHubReleaseStubs.tags(GITHUB, "nightly", "c1");

        JsonNode report = report();

        assertUnknown(indicator(report, "UNRELEASED_CHANGES"), "no version yet");
        assertThat(report.get("status").asString()).isEqualTo("GOOD");
    }

    @Test
    void alertsTurnedOffAreAWarning() {
        Source.ALERTS.answers(okJson("{\"message\":\"Dependabot alerts are disabled for this repository.\"}").withStatus(403));

        JsonNode report = report();

        assertThat(report.get("status").asString()).isEqualTo("WARNING");
        assertThat(indicator(report, "DEPENDENCY_ALERTS").get("status").asString()).isEqualTo("WARNING");
        assertThat(indicator(report, "DEPENDENCY_ALERTS").get("detail").asString()).contains("off");
    }

    @ParameterizedTest
    @EnumSource(Source.class)
    void aMissingPermissionHidesOnlyItsIndicatorsAndIsNamed(Source source) {
        source.answers(source == Source.CHECKS
                ? okJson(GraphQlHistory.error("FORBIDDEN", "Resource not accessible by integration"))
                : okJson("{\"message\":\"Resource not accessible by integration\"}").withStatus(403));

        assertOnlyUnknown(source, report(),
                "GitHub denied access: check that the App has the " + source.permission + " permission");
    }

    @ParameterizedTest
    @EnumSource(Source.class)
    void anErrorOfGitHubHidesOnlyItsIndicators(Source source) {
        source.answers(aResponse().withStatus(500));

        assertOnlyUnknown(source, report(), "GitHub could not answer");
    }

    @Test
    void storedDataIsStillRatedWhenGitHubIsUnreachable() {
        for (Source source : Source.values()) {
            source.answers(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER));
        }

        JsonNode report = report();

        assertThat(statuses(report).keySet()).containsExactlyElementsOf(INDICATORS);
        assertThat(statuses(report).values()).filteredOn("UNKNOWN"::equals).hasSize(4);
        assertThat(report.get("status").asString()).isEqualTo("GOOD");
    }

    @ParameterizedTest
    @EnumSource(Source.class)
    void aRateLimitInAnySourceSaysWhenToRetry(Source source) {
        ResponseDefinitionBuilder limited = source == Source.CHECKS
                ? okJson(GraphQlHistory.error("RATE_LIMITED", "API rate limit exceeded"))
                : okJson("{\"message\":\"API rate limit exceeded\"}").withStatus(403);
        source.answers(limited.withHeader("X-RateLimit-Remaining", "0")
                .withHeader("X-RateLimit-Reset", String.valueOf(Instant.now().plusSeconds(600).getEpochSecond())));

        MvcTestResult response = request(HEALTH);

        assertThat(response).hasStatus(HttpStatus.SERVICE_UNAVAILABLE).hasContentType(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(Integer.parseInt(response.getResponse().getHeader(HttpHeaders.RETRY_AFTER))).isBetween(570, 600);
    }

    @Test
    void requiresAnApiKey() {
        assertThat(mvc.get().uri(HEALTH)).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(mvc.get().uri(HEALTH).header(HttpHeaders.AUTHORIZATION, "Bearer wrong-key")).hasStatus(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void repositoriesTheAppCannotAccessAreNotFound() {
        assertThat(request("/api/v1/repositories/octo-org/unknown/health")).hasStatus(HttpStatus.NOT_FOUND)
                .hasContentType(MediaType.APPLICATION_PROBLEM_JSON);

        catalog.deactivateRepositories(List.of(REPOSITORY_ID));
        assertThat(request(HEALTH)).hasStatus(HttpStatus.NOT_FOUND);
    }

    @ParameterizedTest
    @ValueSource(strings = { "?from=2026-12-01&to=2026-11-01", "?from=2026-11-01&to=2026-11-01",
            "?from=2024-01-01&to=2026-01-01", "?from=yesterday" })
    void explainsAnInvalidPeriod(String query) {
        assertThat(request(HEALTH + query)).hasStatus(HttpStatus.BAD_REQUEST).hasContentType(MediaType.APPLICATION_PROBLEM_JSON);
    }

    private static void assertOnlyUnknown(Source source, JsonNode report, String detail) {
        assertThat(statuses(report).keySet()).containsExactlyElementsOf(INDICATORS);
        for (String name : INDICATORS) {
            if (source.indicators.contains(name)) {
                assertUnknown(indicator(report, name), detail);
            } else {
                assertThat(statuses(report)).containsEntry(name, "GOOD");
            }
        }
        assertThat(report.get("status").asString()).isEqualTo("GOOD");
    }

    private static void assertUnknown(JsonNode indicator, String detail) {
        assertThat(indicator.get("status").asString()).isEqualTo("UNKNOWN");
        assertThat(indicator.get("value").isNull()).isTrue();
        assertThat(indicator.get("detail").asString()).contains(detail);
    }

    private JsonNode report() {
        MvcTestResult response = request(HEALTH);
        assertThat(response).hasStatusOk();
        return json(response);
    }

    private MvcTestResult request(String uri) {
        return mvc.get().uri(uri).header(HttpHeaders.AUTHORIZATION, "Bearer test-api-key").exchange();
    }

    private static JsonNode json(MvcTestResult response) {
        try {
            return json(response.getResponse().getContentAsString());
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static JsonNode json(String content) {
        return JsonMapper.shared().readTree(content);
    }

    private static JsonNode indicator(JsonNode report, String name) {
        for (JsonNode indicator : report.get("indicators")) {
            if (name.equals(indicator.get("name").asString())) {
                return indicator;
            }
        }
        throw new AssertionError("No indicator " + name);
    }

    private static double value(JsonNode report, String name) {
        return indicator(report, name).get("value").asDouble();
    }

    private static Map<String, String> statuses(JsonNode report) {
        Map<String, String> statuses = new LinkedHashMap<>();
        report.get("indicators").forEach(indicator ->
                statuses.put(indicator.get("name").asString(), indicator.get("status").asString()));
        return statuses;
    }

    private Instant daysAgo(int days) {
        return now.minus(Duration.ofDays(days));
    }

    private void imported(String kind) {
        jdbc.sql("""
                        insert into github_history_sync
                            (repository_id, kind, data_since, since, pass_started_at, next_run_at, completed_at)
                        values (:id, :kind, now() - interval '1 year', now(), now(), now(), now())
                        """)
                .param("id", REPOSITORY_ID).param("kind", kind).update();
    }

    private void merged(int number, String title, Instant opened, Duration after, int additions) {
        Instant at = opened.plus(after);
        catalog.savePullRequestIfNewer(new PullRequest(number, REPOSITORY_ID, number, title, "octocat",
                PullRequestState.MERGED, false, additions, 0, 1, "abc", "main", opened, at, at, at, "m" + number, false));
    }

    private void open(int number, Instant updated) {
        catalog.savePullRequestIfNewer(new PullRequest(number, REPOSITORY_ID, number, "feat: open", "octocat",
                PullRequestState.OPEN, false, 1, 0, 1, "abc", "main", updated, null, null, updated, null, false));
    }

    private void review(int number, Instant at) {
        catalog.saveReview(new PullRequestReview(900 + number, number, "hubot", false, ReviewState.APPROVED, at));
    }

    private void issue(int number, Instant opened, Instant answered) {
        catalog.saveIssueIfNewer(new Issue(5000 + number, REPOSITORY_ID, number, "octocat", false, IssueState.OPEN, null,
                opened, null, answered, opened));
    }

    private static void releases(String... releases) {
        GITHUB.stubFor(get(urlPathEqualTo(REPO_PATH + "/releases")).willReturn(okJson("[" + String.join(",", releases) + "]")));
    }

    /** @param publishedAt null for a draft */
    private static String release(String tag, Instant publishedAt) {
        return """
                {"id":1,"tag_name":"%s","name":"%s","body":"","target_commitish":"main","draft":%s,"published_at":%s}"""
                .formatted(tag, tag, publishedAt == null, publishedAt == null ? "null" : "\"" + publishedAt + "\"");
    }

    private static String checks(String defaultBranch, String... pullRequests) {
        var nodes = new ArrayList<String>();
        for (String state : pullRequests) {
            nodes.add("{\"number\":%d,\"statusCheckRollup\":{\"state\":\"%s\"}}".formatted(nodes.size() + 1, state));
        }
        return """
                {"data":{"repository":{"defaultBranchRef":{"target":{"statusCheckRollup":{"state":"%s"}}},
                  "pullRequests":{"totalCount":%d,"nodes":[%s]}}}}"""
                .formatted(defaultBranch, nodes.size(), String.join(",", nodes));
    }

    private static String alerts(String... severities) {
        return Stream.of(severities)
                .map("{\"security_vulnerability\":{\"severity\":\"%s\"}}"::formatted)
                .collect(Collectors.joining(",", "[", "]"));
    }
}
