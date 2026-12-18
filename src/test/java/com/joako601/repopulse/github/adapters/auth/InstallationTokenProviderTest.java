package com.joako601.repopulse.github.adapters.auth;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.matching;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.joako601.repopulse.github.GitHubApiException;
import com.joako601.repopulse.github.adapters.rest.GitHubRestClients;
import com.joako601.repopulse.github.adapters.rest.RateLimitInterceptor;
import com.joako601.repopulse.github.config.GitHubProperties;
import com.joako601.repopulse.support.MutableClock;
import com.joako601.repopulse.support.TestKeys;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.web.client.RestClient;

class InstallationTokenProviderTest {

    @RegisterExtension
    static WireMockExtension github = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort().http2PlainDisabled(true)).build();

    private static final Instant START = Instant.parse("2026-12-01T12:00:00Z");
    private static final String TOKEN_PATH = "/app/installations/42/access_tokens";

    private final MutableClock clock = new MutableClock(START);
    private InstallationTokenProvider provider;

    @BeforeEach
    void setUp() {
        var properties = new GitHubProperties("123", TestKeys.pkcs1Pem(), null, URI.create(github.baseUrl()),
                URI.create(github.baseUrl() + "/graphql"), "2026-03-10", "test-agent", Duration.ofMinutes(5), 0.1, 100);
        RestClient client = GitHubRestClients.base(RestClient.builder(), properties,
                new RateLimitInterceptor(0.1, new SimpleMeterRegistry()), clock).build();
        var signer = new AppJwtSigner("123", PemPrivateKeyLoader.load(TestKeys.pkcs1Pem()), clock);
        provider = new InstallationTokenProvider(client, signer, clock, Duration.ofMinutes(5));
    }

    @Test
    void requestsTokenWithAppJwtAndGitHubHeaders() {
        stubToken("ghs_first", START.plus(Duration.ofHours(1)));

        assertThat(provider.tokenFor(42)).isEqualTo("ghs_first");

        github.verify(postRequestedFor(urlEqualTo(TOKEN_PATH))
                .withHeader("Authorization", matching("Bearer [\\w-]+\\.[\\w-]+\\.[\\w-]+"))
                .withHeader("Accept", equalTo("application/vnd.github+json"))
                .withHeader("X-GitHub-Api-Version", equalTo("2026-03-10"))
                .withHeader("User-Agent", equalTo("test-agent")));
    }

    @Test
    void reusesCachedTokenUntilShortlyBeforeExpiry() {
        stubToken("ghs_first", START.plus(Duration.ofHours(1)));
        provider.tokenFor(42);

        clock.advance(Duration.ofMinutes(54)); // 6 minutes left: still outside the 5-minute skew
        assertThat(provider.tokenFor(42)).isEqualTo("ghs_first");
        github.verify(1, postRequestedFor(urlEqualTo(TOKEN_PATH)));

        stubToken("ghs_second", START.plus(Duration.ofHours(2)));
        clock.advance(Duration.ofMinutes(2)); // 4 minutes left: refresh
        assertThat(provider.tokenFor(42)).isEqualTo("ghs_second");
        github.verify(2, postRequestedFor(urlEqualTo(TOKEN_PATH)));
    }

    @Test
    void invalidateForcesNewToken() {
        stubToken("ghs_first", START.plus(Duration.ofHours(1)));
        provider.tokenFor(42);

        provider.invalidate(42);
        provider.tokenFor(42);

        github.verify(2, postRequestedFor(urlEqualTo(TOKEN_PATH)));
    }

    @Test
    void concurrentCallersShareOneRequest() throws Exception {
        github.stubFor(post(TOKEN_PATH).willReturn(tokenResponse("ghs_once", START.plus(Duration.ofHours(1)))
                .withFixedDelay(200)));

        List<Future<String>> results = new ArrayList<>();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < 16; i++) {
                results.add(executor.submit(() -> provider.tokenFor(42)));
            }
        }

        for (Future<String> result : results) {
            assertThat(result.get()).isEqualTo("ghs_once");
        }
        github.verify(1, postRequestedFor(urlEqualTo(TOKEN_PATH)));
    }

    @Test
    void mapsErrorsToGitHubApiException() {
        github.stubFor(post(TOKEN_PATH).willReturn(aResponse().withStatus(401)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"message\":\"A JSON web token could not be decoded\"}")));

        assertThatThrownBy(() -> provider.tokenFor(42))
                .isInstanceOfSatisfying(GitHubApiException.class, e -> assertThat(e.statusCode()).isEqualTo(401))
                .hasMessageContaining("could not be decoded");
    }

    private void stubToken(String token, Instant expiresAt) {
        github.stubFor(post(TOKEN_PATH).willReturn(tokenResponse(token, expiresAt)));
    }

    private static com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder tokenResponse(String token, Instant expiresAt) {
        return aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json")
                .withBody("""
                        {"token":"%s","expires_at":"%s","permissions":{"pull_requests":"write"}}
                        """.formatted(token, expiresAt));
    }
}
