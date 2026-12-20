package com.joako601.repopulse.support;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.delete;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;

import com.github.tomakehurst.wiremock.WireMockServer;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import tools.jackson.databind.json.JsonMapper;

/**
 * Stubs of the GitHub endpoints this service calls. {@link #defaults} installs a happy-path API so
 * background listeners in unrelated tests do not fail; tests add more specific stubs on top (WireMock
 * prefers the most recently added matching stub).
 */
public final class GitHubStubs {

    public static final String REPO_PATH = "/repos/" + GitHubPayloads.OWNER + "/" + GitHubPayloads.REPO;
    public static final String TOKEN_PATH = "/app/installations/" + GitHubPayloads.INSTALLATION_ID + "/access_tokens";

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private GitHubStubs() {
    }

    public static void defaults(WireMockServer github) {
        github.stubFor(post(urlPathEqualTo(TOKEN_PATH)).willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json")
                .withBody("""
                        {"token":"ghs_test_token","expires_at":"%s"}"""
                        .formatted(Instant.now().plus(1, ChronoUnit.HOURS)))));
        accessibleRepositories(github, GitHubPayloads.REPOSITORY_ID);
        pullRequest(github, GitHubPayloads.pr());
        github.stubFor(get(urlPathEqualTo(REPO_PATH + "/labels")).willReturn(okJson("[]")));
        github.stubFor(post(urlPathEqualTo(REPO_PATH + "/labels")).willReturn(aResponse().withStatus(201)));
        github.stubFor(post(urlPathMatching(REPO_PATH + "/issues/\\d+/labels")).willReturn(okJson("[]")));
        github.stubFor(delete(urlPathMatching(REPO_PATH + "/issues/\\d+/labels/.+")).willReturn(okJson("[]")));
    }

    /** The installation can access exactly these repositories. */
    public static void accessibleRepositories(WireMockServer github, long... ids) {
        String repositories = LongStream.of(ids).mapToObj("{\"id\":%d}"::formatted).collect(Collectors.joining(","));
        github.stubFor(get(urlPathEqualTo("/installation/repositories"))
                .willReturn(okJson("{\"total_count\":%d,\"repositories\":[%s]}".formatted(ids.length, repositories))));
    }

    /** {@code GET /repos/{owner}/{repo}/pulls/{number}} returns this pull request. */
    public static void pullRequest(WireMockServer github, GitHubPayloads.Pr pr) {
        github.stubFor(get(urlPathEqualTo(REPO_PATH + "/pulls/" + pr.number()))
                .willReturn(okJson(JSON.writeValueAsString(GitHubPayloads.pullRequestNode(pr)))));
    }
}
