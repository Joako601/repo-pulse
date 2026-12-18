package com.joako601.repopulse.github.adapters.rest;

import com.joako601.repopulse.github.GitHubRateLimitedException;
import java.io.IOException;
import java.io.InputStream;
import java.time.Clock;
import java.util.Locale;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Turns failed GraphQL calls into the same exceptions as REST ones. It has to be an interceptor:
 * Spring's GraphQL transport skips the status handlers of the {@code RestClient}, and a rate limit can
 * come with status 200 and an error in the body, while the moment to retry is only in the headers.
 */
public final class GraphQlErrorInterceptor implements ClientHttpRequestInterceptor {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final Clock clock;
    private final GitHubErrorHandler errorHandler;

    public GraphQlErrorInterceptor(Clock clock) {
        this.clock = clock;
        this.errorHandler = new GitHubErrorHandler(clock);
    }

    @Override
    public ClientHttpResponse intercept(HttpRequest request, byte[] body, ClientHttpRequestExecution execution)
            throws IOException {
        ClientHttpResponse response = execution.execute(request, body);
        if (response.getStatusCode().isError()) {
            try (response) {
                errorHandler.handle(request, response);
            }
        }
        HttpHeaders headers = response.getHeaders();
        // The last call that fits in the quota also leaves 0 remaining, so the body has to decide.
        if (!RateLimitHeaders.indicateLimit(headers)) {
            return response;
        }
        var buffered = buffer(response);
        if (reportsRateLimit(buffered.bytes())) {
            throw new GitHubRateLimitedException(response.getStatusCode().value(),
                    RateLimitHeaders.retryAfter(headers, clock.instant()));
        }
        return buffered;
    }

    private static BufferedResponse buffer(ClientHttpResponse response) throws IOException {
        try (response; InputStream in = response.getBody()) {
            return new BufferedResponse(response.getStatusCode(), response.getHeaders(), in.readAllBytes());
        }
    }

    private static boolean reportsRateLimit(byte[] body) {
        try {
            for (JsonNode error : JSON.readTree(body).path("errors")) {
                if ("RATE_LIMITED".equals(error.path("type").stringValueOpt().orElse(null))
                        || error.path("message").stringValueOpt().orElse("").toLowerCase(Locale.ROOT).contains("rate limit")) {
                    return true;
                }
            }
            return false;
        } catch (JacksonException e) {
            return false; // not JSON: let the GraphQL client report it
        }
    }
}
