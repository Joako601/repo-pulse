package com.joako601.repopulse.github.adapters.rest;

import com.joako601.repopulse.github.GitHubApiException;
import com.joako601.repopulse.github.adapters.auth.InstallationTokenProvider;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Calls the REST API as an installation: adds its token, renews it once if GitHub answers 401 (e.g.
 * it was revoked early) and follows pagination. GET requests carry the installation id so that
 * {@link ConditionalRequestInterceptor} can serve unchanged resources from its ETag cache.
 */
public final class InstallationRestClient {

    private static final Logger log = LoggerFactory.getLogger(InstallationRestClient.class);
    private static final Pattern NEXT_LINK = Pattern.compile("<([^>]+)>;\\s*rel=\"next\"");

    private final RestClient restClient;
    private final InstallationTokenProvider tokens;
    private final URI apiUrl;

    public InstallationRestClient(RestClient restClient, InstallationTokenProvider tokens, URI apiUrl) {
        this.restClient = restClient;
        this.tokens = tokens;
        this.apiUrl = apiUrl;
    }

    <T> T get(long installationId, Class<T> type, String uri, Object... variables) {
        T body = getEntity(installationId, type, restClient.get().uri(uri, variables)).getBody();
        if (body == null) {
            throw new GitHubApiException(0, "Empty response from GitHub for " + uri);
        }
        return body;
    }

    /** Pages of a listing, in order, and whether there were more than {@code maxPages}. */
    <T> Pages<T> getPages(long installationId, Class<T> type, int maxPages, String uri, Object... variables) {
        List<T> pages = new ArrayList<>();
        ResponseEntity<T> response = getEntity(installationId, type, restClient.get().uri(uri, variables));
        while (true) {
            if (response.getBody() != null) {
                pages.add(response.getBody());
            }
            URI next = nextPage(response.getHeaders());
            if (next == null || pages.size() >= maxPages) {
                return new Pages<>(pages, next != null);
            }
            response = getEntity(installationId, type, restClient.get().uri(next));
        }
    }

    /** Runs any other request; {@code request} receives the headers to apply. */
    <T> T call(long installationId, Function<Consumer<HttpHeaders>, T> request) {
        try {
            return execute(installationId, request);
        } catch (GitHubApiException e) {
            if (e.statusCode() != 401) {
                throw e;
            }
            log.info("GitHub rejected the token for installation {}; retrying with a new one", installationId);
            tokens.invalidate(installationId);
            return execute(installationId, request);
        }
    }

    RestClient restClient() {
        return restClient;
    }

    private <T> ResponseEntity<T> getEntity(long installationId, Class<T> type, RestClient.RequestHeadersSpec<?> spec) {
        return call(installationId, auth -> spec.headers(auth)
                .attribute(ConditionalRequestInterceptor.INSTALLATION_ATTRIBUTE, installationId)
                .retrieve()
                .toEntity(type));
    }

    private <T> T execute(long installationId, Function<Consumer<HttpHeaders>, T> request) {
        String token = tokens.tokenFor(installationId);
        try {
            return request.apply(headers -> headers.setBearerAuth(token));
        } catch (GitHubApiException e) {
            throw e;
        } catch (RestClientException e) {
            throw new GitHubApiException(0, "GitHub request failed: " + e.getMessage(), e);
        }
    }

    /**
     * Follows {@code Link: <...>; rel="next"} only to the configured API origin, so a token is
     * never sent to another host.
     */
    private URI nextPage(HttpHeaders headers) {
        String link = headers.getFirst(HttpHeaders.LINK);
        if (link == null) {
            return null;
        }
        Matcher matcher = NEXT_LINK.matcher(link);
        if (!matcher.find()) {
            return null;
        }
        URI next = URI.create(matcher.group(1));
        boolean sameOrigin = Objects.equals(next.getScheme(), apiUrl.getScheme())
                && Objects.equals(next.getHost(), apiUrl.getHost())
                && next.getPort() == apiUrl.getPort();
        if (!sameOrigin) {
            log.warn("Ignoring pagination link to a different origin: {}", next.getHost());
            return null;
        }
        return next;
    }

    record Pages<T>(List<T> pages, boolean truncated) {
    }
}
