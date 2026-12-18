package com.joako601.repopulse.github.adapters.rest;

import com.joako601.repopulse.github.GitHubApiException;
import com.joako601.repopulse.github.GitHubRateLimitedException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.web.client.RestClient;

/**
 * Turns GitHub error responses into {@link GitHubApiException}s. Rate-limit rejections (429, or 403
 * with no remaining quota or a {@code Retry-After}) become {@link GitHubRateLimitedException} with
 * the moment a retry makes sense.
 */
final class GitHubErrorHandler implements RestClient.ResponseSpec.ErrorHandler {

    private static final int MAX_MESSAGE_LENGTH = 300;

    private final Clock clock;

    GitHubErrorHandler(Clock clock) {
        this.clock = clock;
    }

    @Override
    public void handle(HttpRequest request, ClientHttpResponse response) throws IOException {
        int status = response.getStatusCode().value();
        HttpHeaders headers = response.getHeaders();

        if (status == 429 || status == 403 && RateLimitHeaders.indicateLimit(headers)) {
            throw new GitHubRateLimitedException(status, RateLimitHeaders.retryAfter(headers, clock.instant()));
        }
        // Only the path, never the query string or headers (which carry the token).
        throw new GitHubApiException(status, "GitHub %s %s failed with %d: %s".formatted(
                request.getMethod(), request.getURI().getPath(), status, briefBody(response)));
    }

    private static String briefBody(ClientHttpResponse response) {
        try (InputStream body = response.getBody()) {
            String text = new String(body.readNBytes(MAX_MESSAGE_LENGTH), StandardCharsets.UTF_8);
            return text.replaceAll("[\\r\\n]+", " ");
        } catch (IOException e) {
            return "<unreadable body>";
        }
    }
}
