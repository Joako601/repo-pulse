package com.joako601.repopulse.github.adapters.graphql;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.serverError;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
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
import com.joako601.repopulse.github.domain.PullRequestState;
import com.joako601.repopulse.github.domain.ReviewState;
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
import org.springframework.graphql.client.HttpSyncGraphQlClient;
import org.springframework.web.client.RestClient;

class GraphQlPullRequestHistoryTest {

    @RegisterExtension
    static WireMockExtension github = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort().http2PlainDisabled(true)).build();

    private static final Instant NOW = Instant.parse("2026-12-01T12:00:00Z");
    private static final RepositoryRef REPO = new RepositoryRef(42, "octo-org", "hello-world");

    private final MutableClock clock = new MutableClock(NOW);
    private GraphQlPullRequestHistory history;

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
        history = new GraphQlPullRequestHistory(new GitHubGraphQlClientFactory(client, tokens));
    }

    @Test
    void readsPullRequestsWithReviews() {
        stub(okJson(GraphQlHistory.page("CURSOR-2", GraphQlHistory
                .mergedPr(7, "2026-11-01T10:00:00Z", "2026-11-03T10:00:00Z")
                .readyAt("2026-11-01T15:00:00Z")
                .withReviews(
                        GraphQlHistory.review(900, "Bot", "lint", "COMMENTED", "2026-11-01T10:05:00Z"),
                        GraphQlHistory.review(901, "User", "hubot", "APPROVED", "2026-11-02T10:00:00Z")))));

        var page = history.fetch(REPO, 1001, "CURSOR-1", 50);

        assertThat(page.nextCursor()).isEqualTo("CURSOR-2");
        assertThat(page.entries()).singleElement().satisfies(entry -> {
            var pr = entry.pullRequest();
            assertThat(pr.id()).isEqualTo(1007);
            assertThat(pr.repositoryId()).isEqualTo(1001);
            assertThat(pr.state()).isEqualTo(PullRequestState.MERGED);
            assertThat(pr.additions()).isEqualTo(30);
            assertThat(pr.mergeCommitSha()).isEqualTo("merge-7");
            assertThat(pr.breakingChange()).isTrue();
            assertThat(pr.mergedAt()).isEqualTo(Instant.parse("2026-11-03T10:00:00Z"));
            assertThat(entry.readyForReviewAt()).isEqualTo(Instant.parse("2026-11-01T15:00:00Z"));
            assertThat(entry.reviews()).hasSize(2);
            assertThat(entry.reviews().getFirst().reviewerLogin()).isEqualTo("lint[bot]");
            assertThat(entry.reviews().getFirst().reviewerIsBot()).isTrue();
            assertThat(entry.reviews().getLast().state()).isEqualTo(ReviewState.APPROVED);
        });
        github.verify(postRequestedFor(urlEqualTo("/graphql"))
                .withHeader("Authorization", equalTo("Bearer ghs_token1"))
                .withHeader("User-Agent", equalTo("test-agent"))
                .withRequestBody(matchingJsonPath("$.variables.cursor", equalTo("CURSOR-1")))
                .withRequestBody(matchingJsonPath("$.variables.owner", equalTo("octo-org"))));
    }

    @Test
    void lastPageHasNoCursor() {
        stub(okJson(GraphQlHistory.page(null)));

        var page = history.fetch(REPO, 1001, null, 50);

        assertThat(page.entries()).isEmpty();
        assertThat(page.nextCursor()).isNull();
    }

    @Test
    void rateLimitReportedWithStatus200CarriesRetryTime() {
        stub(okJson(GraphQlHistory.error("RATE_LIMITED", "API rate limit exceeded"))
                .withHeader("X-RateLimit-Remaining", "0")
                .withHeader("X-RateLimit-Reset", String.valueOf(NOW.plusSeconds(600).getEpochSecond())));

        assertThatThrownBy(() -> history.fetch(REPO, 1001, null, 50))
                .isInstanceOfSatisfying(GitHubRateLimitedException.class,
                        e -> assertThat(e.retryAfter()).isEqualTo(NOW.plusSeconds(600)));
    }

    @Test
    void lastCallWithinTheQuotaIsNotARejection() {
        stub(okJson(GraphQlHistory.page(null, GraphQlHistory.openPr(8, "2026-11-01T10:00:00Z", "2026-11-01T10:00:00Z")))
                .withHeader("X-RateLimit-Remaining", "0"));

        assertThat(history.fetch(REPO, 1001, null, 50).entries()).hasSize(1);
    }

    @Test
    void secondaryLimitAndServerErrorsAreMapped() {
        stub(aResponse().withStatus(403).withHeader("Retry-After", "30"));
        assertThatThrownBy(() -> history.fetch(REPO, 1001, null, 50))
                .isInstanceOfSatisfying(GitHubRateLimitedException.class,
                        e -> assertThat(e.retryAfter()).isEqualTo(NOW.plusSeconds(30)));

        stub(serverError());
        assertThatThrownBy(() -> history.fetch(REPO, 1001, null, 50))
                .isInstanceOf(GitHubApiException.class).hasMessageContaining("500");
    }

    @Test
    void missingRepositoryIsAnError() {
        stub(okJson("""
                {"data":{"repository":null},"errors":[{"type":"NOT_FOUND","path":["repository"],
                 "message":"Could not resolve to a Repository"}]}"""));

        assertThatThrownBy(() -> history.fetch(REPO, 1001, null, 50))
                .isInstanceOf(GitHubApiException.class).hasMessageContaining("Could not resolve");
    }

    private static void stub(com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder response) {
        github.stubFor(post(urlEqualTo("/graphql")).willReturn(response));
    }
}
