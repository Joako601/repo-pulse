package com.joako601.repopulse.github.adapters.rest;

import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.joako601.repopulse.github.DependencyAlerts.OpenAlerts;
import com.joako601.repopulse.github.DependencyAlerts.Severity;
import com.joako601.repopulse.github.GitHubApiException;
import com.joako601.repopulse.github.GitHubRateLimitedException;
import com.joako601.repopulse.github.adapters.auth.InstallationTokenProvider;
import com.joako601.repopulse.github.config.GitHubProperties;
import com.joako601.repopulse.shared.RepositoryRef;
import com.joako601.repopulse.support.MutableClock;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.web.client.RestClient;

class RestDependencyAlertsTest {

    @RegisterExtension
    static WireMockExtension github = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort().http2PlainDisabled(true)).build();

    private static final Instant NOW = Instant.parse("2026-12-01T12:00:00Z");
    private static final RepositoryRef REPO = new RepositoryRef(42, "octo-org", "hello-world");
    private static final String PATH = "/repos/octo-org/hello-world/dependabot/alerts";
    private static final String FIRST_PAGE = PATH + "?state=open&per_page=100";
    private static final Map<Severity, Integer> NO_ALERTS =
            Map.of(Severity.CRITICAL, 0, Severity.HIGH, 0, Severity.MEDIUM, 0, Severity.LOW, 0);

    private RestDependencyAlerts alerts;

    @BeforeEach
    void setUp() {
        var properties = new GitHubProperties("123", "unused", null, URI.create(github.baseUrl()),
                URI.create(github.baseUrl() + "/graphql"), "2026-03-10", "test-agent", Duration.ofMinutes(5), 0.1, 100);
        var tokens = mock(InstallationTokenProvider.class);
        given(tokens.tokenFor(anyLong())).willReturn("ghs_token1");
        var rateLimit = new RateLimitInterceptor(0.1, new SimpleMeterRegistry());
        alerts = new RestDependencyAlerts(new InstallationRestClient(
                GitHubRestClients.base(RestClient.builder(), properties, rateLimit, new MutableClock(NOW)).build(),
                tokens, properties.apiUrl()));
    }

    @Test
    void countsTheOpenAlertsOfEveryPageBySeverity() {
        stub(FIRST_PAGE, okJson(page("critical", "medium", "low")).withHeader("Link", next("?after=CURSOR")));
        stub(PATH + "?after=CURSOR", okJson(page("medium", "critical", "medium")));

        assertThat(alerts.open(REPO)).isEqualTo(new OpenAlerts(true,
                Map.of(Severity.CRITICAL, 2, Severity.HIGH, 0, Severity.MEDIUM, 3, Severity.LOW, 1)));
        github.verify(getRequestedFor(urlEqualTo(FIRST_PAGE)).withHeader("Authorization", equalTo("Bearer ghs_token1")));
    }

    @Test
    void withoutAlertsEverySeverityIsZero() {
        stub(FIRST_PAGE, okJson("[]"));

        assertThat(alerts.open(REPO)).isEqualTo(new OpenAlerts(true, NO_ALERTS));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Dependabot alerts are disabled for this repository.",
            "Dependabot alerts are not available for archived repositories." })
    void alertsTurnedOffAreNotAnError(String message) {
        stub(FIRST_PAGE, error(403, message));

        assertThat(alerts.open(REPO)).isEqualTo(new OpenAlerts(false, NO_ALERTS));
    }

    @Test
    void aMissingPermissionIsNotTakenForAlertsTurnedOff() {
        stub(FIRST_PAGE, error(403, "Resource not accessible by integration"));

        assertThat(failure()).isNotInstanceOf(GitHubRateLimitedException.class)
                .extracting(GitHubApiException::statusCode).isEqualTo(403);
    }

    @Test
    void anotherStatusIsAnErrorWhateverItsMessage() {
        stub(FIRST_PAGE, error(404, "Dependabot alerts are disabled for this repository."));

        assertThat(failure().statusCode()).isEqualTo(404);
    }

    @Test
    void rateLimitIsNotTakenForAlertsTurnedOff() {
        stub(FIRST_PAGE, error(403, "API rate limit exceeded")
                .withHeader("X-RateLimit-Remaining", "0")
                .withHeader("X-RateLimit-Reset", String.valueOf(NOW.plusSeconds(600).getEpochSecond())));

        assertThat(failure()).isInstanceOfSatisfying(GitHubRateLimitedException.class,
                e -> assertThat(e.retryAfter()).isEqualTo(NOW.plusSeconds(600)));
    }

    @Test
    void aFailureInALaterPageGivesNoPartialCount() {
        stub(FIRST_PAGE, okJson(page("low")).withHeader("Link", next("?after=CURSOR")));
        stub(PATH + "?after=CURSOR", error(502, "Bad gateway"));

        assertThat(failure().statusCode()).isEqualTo(502);
    }

    @Test
    void refusesToCountOnlyPartOfTheAlerts() {
        stub(FIRST_PAGE, okJson(page("low")).withHeader("Link", next("?state=open&per_page=100")));

        assertThat(failure()).hasMessageContaining("Too many Dependabot alerts");
        github.verify(RestDependencyAlerts.MAX_PAGES, getRequestedFor(urlEqualTo(FIRST_PAGE)));
    }

    private GitHubApiException failure() {
        return catchThrowableOfType(GitHubApiException.class, () -> alerts.open(REPO));
    }

    private static String page(String... severities) {
        return Stream.of(severities)
                .map("{\"number\":1,\"state\":\"open\",\"security_vulnerability\":{\"severity\":\"%s\"}}"::formatted)
                .collect(Collectors.joining(",", "[", "]"));
    }

    private static ResponseDefinitionBuilder error(int status, String message) {
        return okJson("{\"message\":\"" + message + "\",\"status\":\"" + status + "\"}").withStatus(status);
    }

    private static String next(String query) {
        return "<" + github.baseUrl() + PATH + query + ">; rel=\"next\"";
    }

    private static void stub(String url, ResponseDefinitionBuilder response) {
        github.stubFor(get(urlEqualTo(url)).willReturn(response));
    }
}
