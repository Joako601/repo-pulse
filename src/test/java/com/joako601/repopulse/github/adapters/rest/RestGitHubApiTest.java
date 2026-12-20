package com.joako601.repopulse.github.adapters.rest;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.absent;
import static com.github.tomakehurst.wiremock.client.WireMock.delete;
import static com.github.tomakehurst.wiremock.client.WireMock.deleteRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static com.github.tomakehurst.wiremock.stubbing.Scenario.STARTED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.joako601.repopulse.github.GitHubApiException;
import com.joako601.repopulse.github.GitHubRateLimitedException;
import com.joako601.repopulse.github.LabelInfo;
import com.joako601.repopulse.github.adapters.auth.AppJwtSigner;
import com.joako601.repopulse.github.adapters.auth.InstallationTokenProvider;
import com.joako601.repopulse.github.adapters.auth.PemPrivateKeyLoader;
import com.joako601.repopulse.github.adapters.graphql.GitHubGraphQlClientFactory;
import com.joako601.repopulse.github.config.GitHubProperties;
import com.joako601.repopulse.shared.RepositoryRef;
import com.joako601.repopulse.support.MutableClock;
import com.joako601.repopulse.support.TestKeys;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.graphql.client.HttpSyncGraphQlClient;
import org.springframework.web.client.RestClient;

@ExtendWith(OutputCaptureExtension.class)
class RestGitHubApiTest {

    @RegisterExtension
    static WireMockExtension github = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort().http2PlainDisabled(true)).build();

    private static final Instant NOW = Instant.parse("2026-12-01T12:00:00Z");
    private static final RepositoryRef REPO = new RepositoryRef(42, "octo-org", "hello-world");
    private static final String PR_PATH = "/repos/octo-org/hello-world/pulls/7";

    private final MutableClock clock = new MutableClock(NOW);
    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    private InstallationTokenProvider tokens;
    private RestGitHubApi api;
    private final List<Duration> pauses = new ArrayList<>();
    private GitHubProperties properties;

    @BeforeEach
    void setUp() {
        properties = new GitHubProperties("123", TestKeys.pkcs1Pem(), null, URI.create(github.baseUrl()),
                URI.create(github.baseUrl() + "/graphql"), "2026-03-10", "test-agent", Duration.ofMinutes(5), 0.1, 100);
        var rateLimit = new RateLimitInterceptor(properties.rateLimitWarnRatio(), meterRegistry);
        var signer = new AppJwtSigner("123", PemPrivateKeyLoader.load(TestKeys.pkcs1Pem()), clock);
        tokens = new InstallationTokenProvider(
                GitHubRestClients.base(RestClient.builder(), properties, rateLimit, clock).build(),
                signer, clock, properties.tokenRefreshSkew());
        var etag = new ConditionalRequestInterceptor(properties.etagCacheSize(), meterRegistry);
        RestClient client = GitHubRestClients.base(RestClient.builder(), properties, rateLimit, clock)
                .requestInterceptors(list -> list.addFirst(etag))
                .build();
        api = new RestGitHubApi(new InstallationRestClient(client, tokens, properties.apiUrl()), pauses::add);

        stubToken("ghs_token1");
    }

    @Test
    void fetchesPullRequestWithInstallationToken() {
        github.stubFor(get(PR_PATH).willReturn(okJson(PULL_REQUEST_JSON)));

        var pr = api.getPullRequest(REPO, 7);

        assertThat(pr.title()).isEqualTo("feat: something");
        assertThat(pr.body()).isEqualTo("BREAKING CHANGE: yes");
        assertThat(pr.changedLines()).isEqualTo(30);
        assertThat(pr.labels()).containsExactly("bug");
        assertThat(pr.updatedAt()).isEqualTo(Instant.parse("2026-12-01T10:15:00Z"));
        github.verify(getRequestedFor(urlEqualTo(PR_PATH)).withHeader("Authorization", equalTo("Bearer ghs_token1")));
    }

    @Test
    void servesUnchangedResourceFromEtagCache() {
        github.stubFor(get(PR_PATH).withHeader("If-None-Match", absent())
                .willReturn(okJson(PULL_REQUEST_JSON).withHeader("ETag", "\"v1\"")));
        github.stubFor(get(PR_PATH).withHeader("If-None-Match", equalTo("\"v1\""))
                .willReturn(aResponse().withStatus(304)));

        var first = api.getPullRequest(REPO, 7);
        var second = api.getPullRequest(REPO, 7);

        assertThat(second).isEqualTo(first);
        github.verify(1, getRequestedFor(urlEqualTo(PR_PATH)).withHeader("If-None-Match", equalTo("\"v1\"")));
        assertThat(meterRegistry.counter("github.etag.requests", "result", "hit").count()).isEqualTo(1);
    }

    @Test
    void listsLabelsAcrossPages() {
        String labelsPath = "/repos/octo-org/hello-world/labels";
        github.stubFor(get(urlEqualTo(labelsPath + "?per_page=100")).willReturn(okJson("""
                [{"name":"bug","color":"d73a4a","description":"Something is wrong"}]""")
                .withHeader("Link", "<" + github.baseUrl() + labelsPath + "?per_page=100&page=2>; rel=\"next\"")));
        github.stubFor(get(urlEqualTo(labelsPath + "?per_page=100&page=2")).willReturn(okJson("""
                [{"name":"size/S","color":"bfdadc","description":null}]""")));

        assertThat(api.listRepositoryLabels(REPO)).extracting(LabelInfo::name).containsExactly("bug", "size/S");
    }

    @Test
    void doesNotFollowPaginationToAnotherOrigin() {
        github.stubFor(get(urlEqualTo("/repos/octo-org/hello-world/labels?per_page=100")).willReturn(okJson("[]")
                .withHeader("Link", "<https://evil.example/steal?page=2>; rel=\"next\"")));

        assertThat(api.listRepositoryLabels(REPO)).isEmpty();
    }

    @Test
    void createLabelToleratesAlreadyExisting() {
        github.stubFor(post("/repos/octo-org/hello-world/labels").willReturn(aResponse().withStatus(422)
                .withHeader("Content-Type", "application/json")
                .withBody("""
                        {"message":"Validation Failed","errors":[{"resource":"Label","code":"already_exists","field":"name"}]}""")));

        assertThatNoException().isThrownBy(() -> api.createLabel(REPO, new LabelInfo("size/S", "bfdadc", "Small")));
        github.verify(postRequestedFor(urlEqualTo("/repos/octo-org/hello-world/labels"))
                .withRequestBody(equalToJson("""
                        {"name":"size/S","color":"bfdadc","description":"Small"}""")));
    }

    @Test
    void createLabelPropagatesOtherValidationErrors() {
        github.stubFor(post("/repos/octo-org/hello-world/labels").willReturn(aResponse().withStatus(422)
                .withBody("{\"message\":\"Validation Failed\",\"errors\":[{\"code\":\"invalid\",\"field\":\"color\"}]}")));

        assertThatThrownBy(() -> api.createLabel(REPO, new LabelInfo("x", "zzz", null)))
                .isInstanceOfSatisfying(GitHubApiException.class, e -> assertThat(e.statusCode()).isEqualTo(422));
    }

    @Test
    void addsLabels() {
        github.stubFor(post("/repos/octo-org/hello-world/issues/7/labels").willReturn(okJson("[]")));

        api.addLabels(REPO, 7, List.of("type/feat", "size/S"));

        github.verify(postRequestedFor(urlEqualTo("/repos/octo-org/hello-world/issues/7/labels"))
                .withRequestBody(equalToJson("{\"labels\":[\"type/feat\",\"size/S\"]}")));
    }

    @Test
    void removeLabelEncodesSlashAndToleratesMissingLabel() {
        github.stubFor(delete(urlEqualTo("/repos/octo-org/hello-world/issues/7/labels/size%2FS"))
                .willReturn(aResponse().withStatus(404).withBody("{\"message\":\"Label does not exist\"}")));

        assertThatNoException().isThrownBy(() -> api.removeLabel(REPO, 7, "size/S"));
        github.verify(deleteRequestedFor(urlEqualTo("/repos/octo-org/hello-world/issues/7/labels/size%2FS")));
    }

    @Test
    void retriesOnceWithFreshTokenAfter401() {
        github.stubFor(get(PR_PATH).inScenario("revoked").whenScenarioStateIs(STARTED)
                .willReturn(aResponse().withStatus(401).withBody("{\"message\":\"Bad credentials\"}"))
                .willSetStateTo("refreshed"));
        github.stubFor(get(PR_PATH).inScenario("revoked").whenScenarioStateIs("refreshed")
                .willReturn(okJson(PULL_REQUEST_JSON)));
        api.getPullRequest(REPO, 7); // fails, refreshes, succeeds

        github.verify(2, postRequestedFor(urlPathEqualTo("/app/installations/42/access_tokens")));
        github.verify(2, getRequestedFor(urlEqualTo(PR_PATH)));
    }

    @Test
    void mapsExhaustedRateLimitToRateLimitedException() {
        long reset = NOW.plusSeconds(600).getEpochSecond();
        github.stubFor(get(PR_PATH).willReturn(aResponse().withStatus(403)
                .withHeader("X-RateLimit-Limit", "5000")
                .withHeader("X-RateLimit-Remaining", "0")
                .withHeader("X-RateLimit-Reset", String.valueOf(reset))
                .withBody("{\"message\":\"API rate limit exceeded\"}")));

        assertThatThrownBy(() -> api.getPullRequest(REPO, 7))
                .isInstanceOfSatisfying(GitHubRateLimitedException.class,
                        e -> assertThat(e.retryAfter()).isEqualTo(Instant.ofEpochSecond(reset)));
    }

    @Test
    void mapsSecondaryRateLimitWithRetryAfter() {
        github.stubFor(get(PR_PATH).willReturn(aResponse().withStatus(429).withHeader("Retry-After", "30")));

        assertThatThrownBy(() -> api.getPullRequest(REPO, 7))
                .isInstanceOfSatisfying(GitHubRateLimitedException.class,
                        e -> assertThat(e.retryAfter()).isEqualTo(NOW.plusSeconds(30)));
    }

    @Test
    void tracksRemainingQuotaAndWarnsWhenLow(CapturedOutput output) {
        github.stubFor(get(PR_PATH).willReturn(okJson(PULL_REQUEST_JSON)
                .withHeader("X-RateLimit-Limit", "5000")
                .withHeader("X-RateLimit-Remaining", "120")
                .withHeader("X-RateLimit-Reset", "1796126400")
                .withHeader("X-RateLimit-Resource", "core")));

        api.getPullRequest(REPO, 7);
        api.getPullRequest(REPO, 7);

        assertThat(meterRegistry.get("github.ratelimit.remaining").tag("resource", "core").gauge().value())
                .isEqualTo(120);
        assertThat(output.getOut().split("GitHub rate limit low", -1)).hasSize(2); // warned once per window
    }

    @Test
    void graphQlClientUsesInstallationToken() {
        github.stubFor(post("/graphql").willReturn(okJson("{\"data\":{\"viewer\":{\"login\":\"repo-bot\"}}}")));
        HttpSyncGraphQlClient base = HttpSyncGraphQlClient.builder(RestClient.builder()).url(properties.graphqlUrl()).build();

        String login = new GitHubGraphQlClientFactory(base, tokens).forInstallation(42)
                .document("{ viewer { login } }")
                .retrieveSync("viewer.login")
                .toEntity(String.class);

        assertThat(login).isEqualTo("repo-bot");
        github.verify(postRequestedFor(urlEqualTo("/graphql")).withHeader("Authorization", equalTo("Bearer ghs_token1")));
    }

    /** As seen on GitHub: a label created half a second before was rejected when added. */
    @Test
    void retriesAddingALabelThatGitHubDoesNotKnowYet() {
        String path = "/repos/octo-org/hello-world/issues/7/labels";
        github.stubFor(post(path).inScenario("new label").whenScenarioStateIs(STARTED)
                .willReturn(aResponse().withStatus(422).withBody(UNKNOWN_LABEL)).willSetStateTo("known"));
        github.stubFor(post(path).inScenario("new label").whenScenarioStateIs("known").willReturn(okJson("[]")));

        api.addLabels(REPO, 7, List.of("type/perf"));

        github.verify(2, postRequestedFor(urlEqualTo(path)));
        assertThat(pauses).containsExactly(Duration.ofSeconds(1));
    }

    @Test
    void givesUpOnUnknownLabelsAfterAFewAttemptsAndNeverRetriesOtherErrors() {
        String path = "/repos/octo-org/hello-world/issues/7/labels";
        github.stubFor(post(path).willReturn(aResponse().withStatus(422).withBody(UNKNOWN_LABEL)));
        assertThatThrownBy(() -> api.addLabels(REPO, 7, List.of("type/perf"))).isInstanceOf(GitHubApiException.class);
        github.verify(3, postRequestedFor(urlEqualTo(path)));

        github.resetRequests();
        github.stubFor(post(path).willReturn(aResponse().withStatus(422).withBody("{\"message\":\"Validation Failed\"}")));
        assertThatThrownBy(() -> api.addLabels(REPO, 7, List.of("type/perf"))).isInstanceOf(GitHubApiException.class);
        github.verify(1, postRequestedFor(urlEqualTo(path)));
    }

    private static final String UNKNOWN_LABEL = """
            {"message":"Validation Failed","errors":[{"value":"type/perf","resource":"Label","field":"name","code":"invalid"}]}""";

    private void stubToken(String token) {
        github.stubFor(post(urlPathEqualTo("/app/installations/42/access_tokens")).willReturn(aResponse()
                .withStatus(201).withHeader("Content-Type", "application/json")
                .withBody("{\"token\":\"" + token + "\",\"expires_at\":\"" + NOW.plus(Duration.ofHours(1)) + "\"}")));
    }

    private static final String PULL_REQUEST_JSON = """
            {"id":555,"number":7,"title":"feat: something","body":"BREAKING CHANGE: yes","state":"open",
             "draft":false,"additions":20,"deletions":10,"labels":[{"name":"bug"}],
             "updated_at":"2026-12-01T10:15:00Z","merge_commit_sha":null}
            """;
}
