package com.joako601.repopulse.github.adapters.rest;

import com.joako601.repopulse.github.config.GitHubProperties;
import java.time.Clock;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.web.client.RestClient;

/**
 * Applies the settings every GitHub REST client shares: base URL, the headers GitHub expects,
 * error mapping and rate-limit tracking. Starts from Spring Boot's {@link RestClient.Builder} so
 * timeouts and Micrometer observations configured by Boot apply too.
 */
public final class GitHubRestClients {

    public static final String MEDIA_TYPE = "application/vnd.github+json";

    private GitHubRestClients() {
    }

    public static RestClient.Builder base(RestClient.Builder bootBuilder, GitHubProperties properties,
            ClientHttpRequestInterceptor rateLimitInterceptor, Clock clock) {
        return bootBuilder.clone()
                .baseUrl(properties.apiUrl().toString())
                .defaultHeader(HttpHeaders.ACCEPT, MEDIA_TYPE)
                .defaultHeader("X-GitHub-Api-Version", properties.apiVersion())
                .defaultHeader(HttpHeaders.USER_AGENT, properties.userAgent())
                .requestInterceptor(rateLimitInterceptor)
                .defaultStatusHandler(status -> status.isError(), new GitHubErrorHandler(clock));
    }
}
