package com.joako601.repopulse.github.adapters.graphql;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.http.Fault;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.joako601.repopulse.github.GitHubApiException;
import com.joako601.repopulse.github.GitHubRateLimitedException;
import com.joako601.repopulse.github.RepositoryChecks.CheckState;
import com.joako601.repopulse.github.RepositoryChecks.Checks;
import com.joako601.repopulse.github.RepositoryChecks.PullRequestChecks;
import com.joako601.repopulse.github.adapters.auth.InstallationTokenProvider;
import com.joako601.repopulse.github.adapters.rest.GitHubRestClients;
import com.joako601.repopulse.github.adapters.rest.GraphQlErrorInterceptor;
import com.joako601.repopulse.github.adapters.rest.RateLimitInterceptor;
import com.joako601.repopulse.github.config.GitHubProperties;
import com.joako601.repopulse.shared.RepositoryRef;
import com.joako601.repopulse.support.GraphQlHistory;
import com.joako601.repopulse.support.MutableClock;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.graphql.client.HttpSyncGraphQlClient;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

class GraphQlRepositoryChecksTest {

    @RegisterExtension
    static WireMockExtension github = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort().http2PlainDisabled(true)).build();

    private static final Instant NOW = Instant.parse("2026-12-01T12:00:00Z");
    private static final RepositoryRef REPO = new RepositoryRef(42, "octo-org", "hello-world");
    private static final String NO_PULL_REQUESTS = "{\"totalCount\":0,\"nodes\":[]}";

    private final MutableClock clock = new MutableClock(NOW);
    private GraphQlRepositoryChecks checks;

    @BeforeEach
    void setUp() {
        var properties = new GitHubProperties("123", "unused", null, URI.create(github.baseUrl()),
                URI.create(github.baseUrl() + "/graphql"), "2026-03-10", "test-agent", Duration.ofMinutes(5), 0.1, 100);
        var tokens = mock(InstallationTokenProvider.class);
        given(tokens.tokenFor(anyLong())).willReturn("ghs_token1");
        var rateLimit = new RateLimitInterceptor(0.1, new SimpleMeterRegistry());
        var client = HttpSyncGraphQlClient.builder(
                        GitHubRestClients.base(RestClient.builder(), properties, rateLimit, clock)
                                .requestInterceptors(list -> list.addFirst(new GraphQlErrorInterceptor(clock))))
                .url(properties.graphqlUrl())
                .build();
        checks = new GraphQlRepositoryChecks(new GitHubGraphQlClientFactory(client, tokens));
    }

    @Test
    void readsTheDefaultBranchAndOpenPullRequests() {
        stub(okJson(answer(branch("{\"state\":\"SUCCESS\"}"), """
                {"totalCount":130,"nodes":[
                  {"number":9,"statusCheckRollup":{"state":"FAILURE"}},
                  null,
                  {"number":7,"statusCheckRollup":null}]}""")));

        assertThat(checks.current(REPO)).isEqualTo(new Checks(CheckState.SUCCESS, List.of(
                new PullRequestChecks(9, CheckState.FAILURE), new PullRequestChecks(7, CheckState.NONE)), 130));
        github.verify(postRequestedFor(urlEqualTo("/graphql"))
                .withHeader("Authorization", equalTo("Bearer ghs_token1"))
                .withRequestBody(matchingJsonPath("$.variables.owner", equalTo("octo-org")))
                .withRequestBody(matchingJsonPath("$.variables.name", equalTo("hello-world"))));
    }

    @ParameterizedTest
    @CsvSource({ "SUCCESS,SUCCESS", "FAILURE,FAILURE", "ERROR,FAILURE", "PENDING,PENDING", "EXPECTED,PENDING" })
    void mapsEveryStateOfGitHub(String gitHub, CheckState expected) {
        String rollup = "{\"state\":\"" + gitHub + "\"}";
        stub(okJson(answer(branch(rollup),
                "{\"totalCount\":1,\"nodes\":[{\"number\":7,\"statusCheckRollup\":" + rollup + "}]}")));

        var current = checks.current(REPO);

        assertThat(current.defaultBranch()).isEqualTo(expected);
        assertThat(current.openPullRequests()).containsExactly(new PullRequestChecks(7, expected));
    }

    @Test
    void aCommitWithoutChecksAndAnEmptyRepositoryHaveNone() {
        stub(okJson(answer(branch("null"), NO_PULL_REQUESTS)));
        assertThat(checks.current(REPO)).isEqualTo(new Checks(CheckState.NONE, List.of(), 0));

        stub(okJson(answer("null", NO_PULL_REQUESTS)));
        assertThat(checks.current(REPO)).isEqualTo(new Checks(CheckState.NONE, List.of(), 0));
    }

    @Test
    void asksForTheHundredOpenPullRequestsUpdatedLast() {
        stub(okJson(answer("null", NO_PULL_REQUESTS)));

        checks.current(REPO);

        String body = github.getAllServeEvents().getFirst().getRequest().getBodyAsString();
        assertThat(JsonMapper.shared().readTree(body).get("query").asString())
                .contains("states: OPEN").contains("first: 100").contains("orderBy: {field: UPDATED_AT, direction: DESC}");
    }

    @Test
    void aMissingPermissionIsForbiddenEvenIfPartOfTheDataCame() {
        // The null states would otherwise look like commits without checks.
        stub(okJson("""
                {"data":{"repository":{"defaultBranchRef":{"target":{"statusCheckRollup":null}},
                  "pullRequests":{"totalCount":1,"nodes":[{"number":7,"statusCheckRollup":null}]}}},
                 "errors":[
                  {"type":"INTERNAL","path":["repository"],"message":"Something went wrong"},
                  {"type":"FORBIDDEN","path":["repository","defaultBranchRef","target","statusCheckRollup"],
                   "message":"Resource not accessible by integration"}]}"""));

        assertThat(failure()).hasMessageContaining("octo-org/hello-world")
                .hasMessageContaining("Resource not accessible by integration")
                .extracting(GitHubApiException::statusCode).isEqualTo(403);
    }

    @Test
    void anyOtherErrorIsAFailureEvenIfPartOfTheDataCame() {
        stub(okJson("""
                {"data":{"repository":{"defaultBranchRef":{"target":{"statusCheckRollup":{"state":"SUCCESS"}}},
                  "pullRequests":{"totalCount":1,"nodes":[null]}}},
                 "errors":[{"path":["repository","pullRequests","nodes",0],"message":"Something went wrong"}]}"""));

        assertThat(failure()).hasMessageContaining("Something went wrong")
                .extracting(GitHubApiException::statusCode).isEqualTo(200);
    }

    @Test
    void aMissingRepositoryIsAFailure() {
        stub(okJson(GraphQlHistory.error("NOT_FOUND", "Could not resolve to a Repository")));
        assertThat(failure()).hasMessageContaining("Could not resolve")
                .extracting(GitHubApiException::statusCode).isEqualTo(200);

        stub(okJson("{\"data\":{\"repository\":null}}"));
        assertThat(failure()).hasMessageContaining("no repository");
    }

    @Test
    void rateLimitCarriesRetryTime() {
        stub(okJson(GraphQlHistory.error("RATE_LIMITED", "API rate limit exceeded"))
                .withHeader("X-RateLimit-Remaining", "0")
                .withHeader("X-RateLimit-Reset", String.valueOf(NOW.plusSeconds(600).getEpochSecond())));

        assertThat(failure()).isInstanceOfSatisfying(GitHubRateLimitedException.class,
                e -> assertThat(e.retryAfter()).isEqualTo(NOW.plusSeconds(600)));
    }

    @Test
    void httpErrorsKeepTheirStatus() {
        stub(aResponse().withStatus(502).withBody("Bad gateway"));

        assertThat(failure().statusCode()).isEqualTo(502);
    }

    @Test
    void connectionFailuresAndUnreadableAnswersAreApiFailures() {
        stub(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER));
        assertThat(failure().statusCode()).isZero();

        stub(aResponse().withHeader("Content-Type", "text/html").withBody("<html></html>"));
        assertThat(failure().statusCode()).isZero();
    }

    private GitHubApiException failure() {
        return catchThrowableOfType(GitHubApiException.class, () -> checks.current(REPO));
    }

    private static String branch(String rollup) {
        return "{\"target\":{\"statusCheckRollup\":" + rollup + "}}";
    }

    private static String answer(String defaultBranchRef, String pullRequests) {
        return "{\"data\":{\"repository\":{\"defaultBranchRef\":" + defaultBranchRef + ",\"pullRequests\":" + pullRequests + "}}}";
    }

    private static void stub(ResponseDefinitionBuilder response) {
        github.stubFor(post(urlEqualTo("/graphql")).willReturn(response));
    }
}
