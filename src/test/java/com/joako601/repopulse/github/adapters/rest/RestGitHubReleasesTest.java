package com.joako601.repopulse.github.adapters.rest;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.patch;
import static com.github.tomakehurst.wiremock.client.WireMock.patchRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.joako601.repopulse.github.GitHubApiException;
import com.joako601.repopulse.github.GitHubReleases.Commit;
import com.joako601.repopulse.github.GitHubReleases.DraftContent;
import com.joako601.repopulse.github.GitHubReleases.Release;
import com.joako601.repopulse.github.GitHubReleases.Tag;
import com.joako601.repopulse.github.adapters.auth.InstallationTokenProvider;
import com.joako601.repopulse.github.config.GitHubProperties;
import com.joako601.repopulse.shared.RepositoryRef;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.web.client.RestClient;

class RestGitHubReleasesTest {

    @RegisterExtension
    static WireMockExtension github = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort().http2PlainDisabled(true)).build();

    private static final RepositoryRef REPO = new RepositoryRef(42, "octo-org", "hello-world");
    private static final String PATH = "/repos/octo-org/hello-world";
    private static final String RELEASE = """
            {"id":5,"tag_name":"v1.1.0","name":"v1.1.0","body":"notes","target_commitish":"abc","draft":true,
             "author":{"login":"repo-pulse[bot]","type":"Bot"}}""";

    private RestGitHubReleases releases;

    @BeforeEach
    void setUp() {
        var properties = new GitHubProperties("123", "unused", null, URI.create(github.baseUrl()),
                URI.create(github.baseUrl() + "/graphql"), "2026-03-10", "test-agent", Duration.ofMinutes(5), 0.1, 100);
        var tokens = mock(InstallationTokenProvider.class);
        given(tokens.tokenFor(anyLong())).willReturn("ghs_token1");
        var rateLimit = new RateLimitInterceptor(0.1, new SimpleMeterRegistry());
        releases = new RestGitHubReleases(new InstallationRestClient(
                GitHubRestClients.base(RestClient.builder(), properties, rateLimit, Clock.systemUTC()).build(),
                tokens, properties.apiUrl()));
    }

    @Test
    void readsDefaultBranchAndItsLastCommit() {
        github.stubFor(get(urlEqualTo(PATH)).willReturn(okJson("{\"default_branch\":\"release/main\"}")));
        // A slash in a branch name must not be taken for a path separator.
        github.stubFor(get(urlEqualTo(PATH + "/branches/release%2Fmain"))
                .willReturn(okJson("{\"commit\":{\"sha\":\"abc\"}}")));

        assertThat(releases.headCommit(REPO, releases.defaultBranch(REPO))).isEqualTo("abc");
    }

    @Test
    void theDateOfACommitIsThatOfItsCommitter() {
        // The author date stays the original one when a commit is rebased or cherry-picked.
        github.stubFor(get(urlEqualTo(PATH + "/commits/abc")).willReturn(okJson("""
                {"sha":"abc","commit":{"author":{"name":"octocat","date":"2026-11-01T10:00:00Z"},
                 "committer":{"name":"GitHub","date":"2026-12-01T12:30:00Z"}}}""")));

        assertThat(releases.commitDate(REPO, "abc")).isEqualTo(Instant.parse("2026-12-01T12:30:00Z"));
    }

    @Test
    void followsPagesOfTagsAndCommits() {
        github.stubFor(get(urlEqualTo(PATH + "/tags?per_page=100")).willReturn(
                okJson("[{\"name\":\"v1.0.0\",\"commit\":{\"sha\":\"a\"}}]").withHeader("Link", next("/tags?page=2"))));
        github.stubFor(get(urlEqualTo(PATH + "/tags?page=2")).willReturn(
                okJson("[{\"name\":\"v0.9.0\",\"commit\":{\"sha\":\"b\"}}]")));
        github.stubFor(get(urlEqualTo(PATH + "/compare/a...c?per_page=100")).willReturn(
                okJson("{\"commits\":[{\"sha\":\"b\",\"parents\":[{\"sha\":\"a\"}]}]}").withHeader("Link", next("/compare/2"))));
        github.stubFor(get(urlEqualTo(PATH + "/compare/2")).willReturn(
                okJson("{\"commits\":[{\"sha\":\"c\",\"parents\":[{\"sha\":\"b\"},{\"sha\":\"x\"}]}]}")));

        assertThat(releases.listTags(REPO)).containsExactly(new Tag("v1.0.0", "a"), new Tag("v0.9.0", "b"));
        assertThat(releases.commitsBetween(REPO, "a", "c"))
                .containsExactly(new Commit("b", List.of("a")), new Commit("c", List.of("b", "x")));
    }

    @Test
    void refusesToAnswerWithOnlyPartOfTheCommits() {
        github.stubFor(get(urlEqualTo(PATH + "/compare/a...c?per_page=100")).willReturn(
                okJson("{\"commits\":[]}").withHeader("Link", next("/compare/a...c?per_page=100"))));

        assertThatThrownBy(() -> releases.commitsBetween(REPO, "a", "c"))
                .isInstanceOf(GitHubApiException.class).hasMessageContaining("Too many commits");
    }

    @Test
    void createsAndUpdatesDrafts() {
        github.stubFor(post(urlEqualTo(PATH + "/releases")).willReturn(okJson(RELEASE).withStatus(201)));
        github.stubFor(patch(urlEqualTo(PATH + "/releases/5")).willReturn(okJson(RELEASE)));
        var content = new DraftContent("v1.1.0", "v1.1.0", "notes", "abc");

        assertThat(releases.createDraft(REPO, content)).isEqualTo(new Release(5, "v1.1.0", "v1.1.0", "notes", "abc",
                true, true, null));
        releases.updateDraft(REPO, 5, content);

        github.verify(postRequestedFor(urlEqualTo(PATH + "/releases"))
                .withHeader("Authorization", equalTo("Bearer ghs_token1"))
                .withRequestBody(equalToJson("""
                        {"tag_name":"v1.1.0","name":"v1.1.0","body":"notes","target_commitish":"abc","draft":true}""")));
        // Sending "draft" could unpublish a release published a moment before.
        github.verify(patchRequestedFor(urlEqualTo(PATH + "/releases/5")).withRequestBody(equalToJson("""
                {"tag_name":"v1.1.0","name":"v1.1.0","body":"notes","target_commitish":"abc"}""")));
    }

    @Test
    void readsWhenAReleaseWasPublished() {
        github.stubFor(get(urlEqualTo(PATH + "/releases/5")).willReturn(okJson("""
                {"id":5,"tag_name":"v1.1.0","name":"v1.1.0","body":"notes","target_commitish":"abc","draft":false,
                 "created_at":"2026-11-30T08:00:00Z","published_at":"2026-12-01T12:30:00Z",
                 "author":{"login":"octocat","type":"User"}}""")));
        github.stubFor(get(urlEqualTo(PATH + "/releases/6")).willReturn(okJson("""
                {"id":6,"tag_name":"v1.2.0","name":"v1.2.0","body":"notes","target_commitish":"abc","draft":true,
                 "created_at":"2026-11-30T08:00:00Z","published_at":null,"author":{"login":"octocat","type":"User"}}""")));

        assertThat(releases.findRelease(REPO, 5)).contains(new Release(5, "v1.1.0", "v1.1.0", "notes", "abc", false,
                false, Instant.parse("2026-12-01T12:30:00Z")));
        assertThat(releases.findRelease(REPO, 6)).hasValueSatisfying(
                draft -> assertThat(draft.publishedAt()).isNull());
    }

    @Test
    void missingReleaseIsEmptyButOtherErrorsAreNot() {
        github.stubFor(get(urlEqualTo(PATH + "/releases/5")).willReturn(aResponse().withStatus(404)));
        github.stubFor(get(urlEqualTo(PATH + "/releases/6")).willReturn(aResponse().withStatus(403)));

        assertThat(releases.findRelease(REPO, 5)).isEmpty();
        assertThatThrownBy(() -> releases.findRelease(REPO, 6)).isInstanceOf(GitHubApiException.class);
    }

    private static String next(String path) {
        return "<" + github.baseUrl() + PATH + path + ">; rel=\"next\"";
    }
}
