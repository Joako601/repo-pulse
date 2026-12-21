package com.joako601.repopulse.github.config;

import com.joako601.repopulse.github.DependencyAlerts;
import com.joako601.repopulse.github.GitHubApi;
import com.joako601.repopulse.github.GitHubReleases;
import com.joako601.repopulse.github.RepositoryChecks;
import com.joako601.repopulse.github.adapters.auth.AppJwtSigner;
import com.joako601.repopulse.github.adapters.auth.InstallationTokenProvider;
import com.joako601.repopulse.github.adapters.auth.PemPrivateKeyLoader;
import com.joako601.repopulse.github.adapters.graphql.GitHubGraphQlClientFactory;
import com.joako601.repopulse.github.adapters.graphql.GraphQlIssueHistory;
import com.joako601.repopulse.github.adapters.graphql.GraphQlPullRequestHistory;
import com.joako601.repopulse.github.adapters.graphql.GraphQlRepositoryChecks;
import com.joako601.repopulse.github.adapters.rest.ConditionalRequestInterceptor;
import com.joako601.repopulse.github.adapters.rest.GitHubRestClients;
import com.joako601.repopulse.github.adapters.rest.GraphQlErrorInterceptor;
import com.joako601.repopulse.github.adapters.rest.InstallationRestClient;
import com.joako601.repopulse.github.adapters.rest.RateLimitInterceptor;
import com.joako601.repopulse.github.adapters.rest.RestDependencyAlerts;
import com.joako601.repopulse.github.adapters.rest.RestGitHubApi;
import com.joako601.repopulse.github.adapters.rest.RestGitHubReleases;
import com.joako601.repopulse.github.adapters.rest.RestInstallationRepositories;
import com.joako601.repopulse.github.application.InstallationRepositories;
import com.joako601.repopulse.github.application.IssueHistory;
import com.joako601.repopulse.github.application.PullRequestHistory;
import io.micrometer.core.instrument.MeterRegistry;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.graphql.client.HttpSyncGraphQlClient;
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
    InstallationRestClient installationRestClient(RestClient.Builder restClientBuilder, GitHubProperties properties,
            RateLimitInterceptor rateLimitInterceptor, InstallationTokenProvider tokens, Clock clock,
            MeterRegistry meterRegistry) {
        var etagCache = new ConditionalRequestInterceptor(properties.etagCacheSize(), meterRegistry);
        RestClient apiClient = GitHubRestClients.base(restClientBuilder, properties, rateLimitInterceptor, clock)
                // Outermost, so the rate-limit interceptor still sees the real 304 and its headers.
                .requestInterceptors(interceptors -> interceptors.addFirst(etagCache))
                .build();
        return new InstallationRestClient(apiClient, tokens, properties.apiUrl());
    }

    @Bean
    GitHubApi gitHubApi(InstallationRestClient client) {
        return new RestGitHubApi(client);
    }

    @Bean
    GitHubReleases gitHubReleases(InstallationRestClient client) {
        return new RestGitHubReleases(client);
    }

    @Bean
    InstallationRepositories installationRepositories(InstallationRestClient client) {
        return new RestInstallationRepositories(client);
    }

    @Bean
    GitHubGraphQlClientFactory gitHubGraphQlClientFactory(RestClient.Builder restClientBuilder,
            GitHubProperties properties, RateLimitInterceptor rateLimitInterceptor, InstallationTokenProvider tokens,
            Clock clock) {
        HttpSyncGraphQlClient baseClient = HttpSyncGraphQlClient.builder(
                        GitHubRestClients.base(restClientBuilder, properties, rateLimitInterceptor, clock)
                                // Outermost, so the quota is recorded before a rejection is raised.
                                .requestInterceptors(interceptors ->
                                        interceptors.addFirst(new GraphQlErrorInterceptor(clock))))
                .url(properties.graphqlUrl())
                .build();
        return new GitHubGraphQlClientFactory(baseClient, tokens);
    }

    @Bean
    PullRequestHistory pullRequestHistory(GitHubGraphQlClientFactory clients) {
        return new GraphQlPullRequestHistory(clients);
    }

    @Bean
    IssueHistory issueHistory(GitHubGraphQlClientFactory clients) {
        return new GraphQlIssueHistory(clients);
    }

    @Bean
    RepositoryChecks repositoryChecks(GitHubGraphQlClientFactory clients) {
        return new GraphQlRepositoryChecks(clients);
    }

    @Bean
    DependencyAlerts dependencyAlerts(InstallationRestClient client) {
        return new RestDependencyAlerts(client);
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
