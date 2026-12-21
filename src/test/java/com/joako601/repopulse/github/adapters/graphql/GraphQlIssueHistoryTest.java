package com.joako601.repopulse.github.adapters.graphql;

import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static com.joako601.repopulse.support.GraphQlHistory.actor;
import static com.joako601.repopulse.support.GraphQlHistory.comment;
import static com.joako601.repopulse.support.GraphQlHistory.openIssue;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.joako601.repopulse.github.GitHubApiException;
import com.joako601.repopulse.github.GitHubRateLimitedException;
import com.joako601.repopulse.github.adapters.auth.InstallationTokenProvider;
import com.joako601.repopulse.github.adapters.rest.GitHubRestClients;
import com.joako601.repopulse.github.adapters.rest.GraphQlErrorInterceptor;
import com.joako601.repopulse.github.adapters.rest.RateLimitInterceptor;
import com.joako601.repopulse.github.config.GitHubProperties;
import com.joako601.repopulse.github.domain.Issue;
import com.joako601.repopulse.github.domain.IssueState;
import com.joako601.repopulse.shared.RepositoryRef;
import com.joako601.repopulse.support.GraphQlHistory;
import com.joako601.repopulse.support.MutableClock;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.graphql.client.HttpSyncGraphQlClient;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

class GraphQlIssueHistoryTest {

    @RegisterExtension
    static WireMockExtension github = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort().http2PlainDisabled(true)).build();

    private static final Instant NOW = Instant.parse("2026-12-01T12:00:00Z");
    private static final RepositoryRef REPO = new RepositoryRef(42, "octo-org", "hello-world");

    private final MutableClock clock = new MutableClock(NOW);
    private GraphQlIssueHistory history;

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
        history = new GraphQlIssueHistory(new GitHubGraphQlClientFactory(client, tokens));
    }

    private static final String OPENED = "2026-11-01T10:00:00Z";
    private static final String UPDATED = "2026-11-05T10:00:00Z";

    @Test
    void readsIssues() {
        stub(okJson(GraphQlHistory.issuePage("CURSOR-2",
                openIssue(3, OPENED, UPDATED).closed("NOT_PLANNED", "2026-11-04T10:00:00Z")
                        .withComments(comment(actor("User", "hubot"), "2026-11-02T10:00:00Z")),
                openIssue(4, OPENED, UPDATED).by(actor("Bot", "renovate")),
                openIssue(5, OPENED, UPDATED).by("null"))));

        var page = history.fetch(REPO, 1001, "CURSOR-1", 50);

        Instant opened = Instant.parse(OPENED);
        Instant updated = Instant.parse(UPDATED);
        assertThat(page.nextCursor()).isEqualTo("CURSOR-2");
        assertThat(page.issues()).containsExactly(
                new Issue(5003, 1001, 3, "octocat", false, IssueState.CLOSED, "not_planned", opened,
                        Instant.parse("2026-11-04T10:00:00Z"), Instant.parse("2026-11-02T10:00:00Z"), updated),
                new Issue(5004, 1001, 4, "renovate[bot]", true, IssueState.OPEN, null, opened, null, null, updated),
                new Issue(5005, 1001, 5, null, false, IssueState.OPEN, null, opened, null, null, updated));
        github.verify(postRequestedFor(urlEqualTo("/graphql"))
                .withHeader("Authorization", equalTo("Bearer ghs_token1"))
                .withRequestBody(matchingJsonPath("$.variables.cursor", equalTo("CURSOR-1")))
                .withRequestBody(matchingJsonPath("$.variables.pageSize", equalTo("50")))
                .withRequestBody(matchingJsonPath("$.variables.owner", equalTo("octo-org")))
                .withRequestBody(matchingJsonPath("$.variables.name", equalTo("hello-world"))));
    }

    @ParameterizedTest
    @CsvSource({ "COMPLETED,completed", "NOT_PLANNED,not_planned", "REOPENED,reopened", "DUPLICATE,duplicate" })
    void stateReasonIsInLowerCaseLikeInWebhooks(String graphQl, String webhook) {
        stub(okJson(GraphQlHistory.issuePage(null, openIssue(3, OPENED, UPDATED).closed(graphQl, UPDATED))));

        assertThat(history.fetch(REPO, 1001, null, 50).issues()).extracting(Issue::stateReason).containsExactly(webhook);
    }

    @Test
    void firstResponseIsTheEarliestCommentOfSomeoneElseWhoIsNotABot() {
        assertThat(firstResponse(
                comment(actor("User", "octocat"), "2026-11-01T11:00:00Z"),
                comment(actor("User", "OctoCat"), "2026-11-01T11:30:00Z"),
                comment(actor("Bot", "stale"), "2026-11-01T12:00:00Z"),
                "null",
                comment(actor("User", "hubot"), "2026-11-03T10:00:00Z"),
                comment(actor("User", "monalisa"), "2026-11-02T10:00:00Z")))
                .isEqualTo(Instant.parse("2026-11-02T10:00:00Z"));
    }

    @Test
    void aCommentOfADeletedAccountIsAResponse() {
        assertThat(firstResponse(comment("null", "2026-11-02T10:00:00Z"))).isEqualTo(Instant.parse("2026-11-02T10:00:00Z"));
    }

    @Test
    void theAuthorAndBotsDoNotRespond() {
        assertThat(firstResponse(
                comment(actor("User", "octocat"), "2026-11-01T11:00:00Z"),
                comment(actor("Bot", "stale"), "2026-11-01T12:00:00Z"))).isNull();
    }

    @Test
    void requestsNoTitleNorTextAndOnlyTheFirstComments() {
        stub(okJson(GraphQlHistory.issuePage(null)));

        history.fetch(REPO, 1001, null, 50);

        String body = github.getAllServeEvents().getFirst().getRequest().getBodyAsString();
        String fields = JsonMapper.shared().readTree(body).get("query").asString().replaceAll("#.*", "");
        assertThat(fields).contains("comments(first: 20)").contains("orderBy: {field: UPDATED_AT, direction: DESC}")
                .doesNotContainPattern("(?i)title|body|text");
    }

    @Test
    void lastPageHasNoCursor() {
        // GitHub gives the end of the last page too.
        stub(okJson("""
                {"data":{"repository":{"issues":{"pageInfo":{"hasNextPage":false,"endCursor":"END"},"nodes":[]}}}}"""));

        var page = history.fetch(REPO, 1001, null, 50);

        assertThat(page.issues()).isEmpty();
        assertThat(page.nextCursor()).isNull();
    }

    @Test
    void keepsWhatCameInAPartialAnswer() {
        stub(okJson("""
                {"data":{"repository":{"issues":{"pageInfo":{"hasNextPage":false,"endCursor":null},"nodes":[null,
                  {"fullDatabaseId":"5003","number":3,"author":null,"state":"OPEN","stateReason":null,
                   "createdAt":"2026-11-01T10:00:00Z","updatedAt":"2026-11-01T10:00:00Z","closedAt":null,"comments":null}]}}},
                 "errors":[{"type":"INTERNAL","path":["repository","issues","nodes",0],"message":"Something went wrong"}]}"""));

        assertThat(history.fetch(REPO, 1001, null, 50).issues()).extracting(Issue::number).containsExactly(3);
    }

    @Test
    void missingRepositoryIsAnError() {
        stub(okJson("""
                {"data":{"repository":null},"errors":[{"type":"NOT_FOUND","path":["repository"],
                 "message":"Could not resolve to a Repository"}]}"""));

        assertThatThrownBy(() -> history.fetch(REPO, 1001, null, 50))
                .isInstanceOf(GitHubApiException.class).hasMessageContaining("no issues").hasMessageContaining("Could not resolve");
    }

    @Test
    void rateLimitCarriesRetryTime() {
        stub(okJson(GraphQlHistory.error("RATE_LIMITED", "API rate limit exceeded"))
                .withHeader("X-RateLimit-Remaining", "0")
                .withHeader("X-RateLimit-Reset", String.valueOf(NOW.plusSeconds(600).getEpochSecond())));

        assertThatThrownBy(() -> history.fetch(REPO, 1001, null, 50))
                .isInstanceOfSatisfying(GitHubRateLimitedException.class,
                        e -> assertThat(e.retryAfter()).isEqualTo(NOW.plusSeconds(600)));
    }

    private Instant firstResponse(String... comments) {
        stub(okJson(GraphQlHistory.issuePage(null, openIssue(3, OPENED, UPDATED).withComments(comments))));
        return history.fetch(REPO, 1001, null, 50).issues().getFirst().firstResponseAt();
    }

    private static void stub(com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder response) {
        github.stubFor(post(urlEqualTo("/graphql")).willReturn(response));
    }
}
