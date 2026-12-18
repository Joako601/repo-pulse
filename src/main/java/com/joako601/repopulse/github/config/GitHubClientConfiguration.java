package com.joako601.repopulse.github.config;

import com.joako601.repopulse.github.GitHubApi;
import com.joako601.repopulse.github.adapters.auth.AppJwtSigner;
import com.joako601.repopulse.github.adapters.auth.InstallationTokenProvider;
import com.joako601.repopulse.github.adapters.auth.PemPrivateKeyLoader;
import com.joako601.repopulse.github.adapters.graphql.GitHubGraphQlClientFactory;
import com.joako601.repopulse.github.adapters.rest.ConditionalRequestInterceptor;
import com.joako601.repopulse.github.adapters.rest.GitHubRestClients;
import com.joako601.repopulse.github.adapters.rest.RateLimitInterceptor;
import com.joako601.repopulse.github.adapters.rest.RestGitHubApi;
import io.micrometer.core.instrument.MeterRegistry;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.graphql.client.HttpSyncGraphQlClient;
import org.springframework.http.HttpHeaders;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

/**
 * Wires the GitHub clients. The private key is read once at startup, so a missing or unreadable
 * key fails the boot instead of the first webhook.
 */
@Configuration(proxyBeanMethods = false)
class GitHubClientConfiguration {

    @Bean
    RateLimitInterceptor gitHubRateLimitInterceptor(GitHubProperties properties, MeterRegistry meterRegistry) {
        return new RateLimitInterceptor(properties.rateLimitWarnRatio(), meterRegistry);
    }

    @Bean
    AppJwtSigner appJwtSigner(GitHubProperties properties, Clock clock) {
        return new AppJwtSigner(properties.appId(), PemPrivateKeyLoader.load(readPem(properties)), clock);
    }

    @Bean
    InstallationTokenProvider installationTokenProvider(RestClient.Builder restClientBuilder,
            GitHubProperties properties, RateLimitInterceptor rateLimitInterceptor, AppJwtSigner jwtSigner,
            Clock clock) {
        RestClient appClient = GitHubRestClients.base(restClientBuilder, properties, rateLimitInterceptor, clock).build();
        return new InstallationTokenProvider(appClient, jwtSigner, clock, properties.tokenRefreshSkew());
    }

    @Bean
    GitHubApi gitHubApi(RestClient.Builder restClientBuilder, GitHubProperties properties,
            RateLimitInterceptor rateLimitInterceptor, InstallationTokenProvider tokens, Clock clock,
            MeterRegistry meterRegistry) {
        var etagCache = new ConditionalRequestInterceptor(properties.etagCacheSize(), meterRegistry);
        RestClient apiClient = GitHubRestClients.base(restClientBuilder, properties, rateLimitInterceptor, clock)
                // Outermost, so the rate-limit interceptor still sees the real 304 and its headers.
                .requestInterceptors(interceptors -> interceptors.addFirst(etagCache))
                .build();
        return new RestGitHubApi(apiClient, tokens, properties.apiUrl());
    }

    @Bean
    GitHubGraphQlClientFactory gitHubGraphQlClientFactory(RestClient.Builder restClientBuilder,
            GitHubProperties properties, RateLimitInterceptor rateLimitInterceptor, InstallationTokenProvider tokens) {
        HttpSyncGraphQlClient baseClient = HttpSyncGraphQlClient.builder(restClientBuilder.clone()
                        .defaultHeader(HttpHeaders.USER_AGENT, properties.userAgent())
                        .requestInterceptor(rateLimitInterceptor))
                .url(properties.graphqlUrl())
                .build();
        return new GitHubGraphQlClientFactory(baseClient, tokens);
    }

    private static String readPem(GitHubProperties properties) {
        if (StringUtils.hasText(properties.privateKey())) {
            return properties.privateKey();
        }
        try {
            return Files.readString(Path.of(properties.privateKeyPath()));
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read GitHub App private key file " + properties.privateKeyPath(), e);
        }
    }
}
