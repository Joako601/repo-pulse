package com.joako601.repopulse.github.adapters.graphql;

import com.joako601.repopulse.github.adapters.auth.InstallationTokenProvider;
import org.springframework.graphql.client.HttpSyncGraphQlClient;
import org.springframework.http.HttpHeaders;

/**
 * Hands out GraphQL clients authenticated as a given installation. Prepared for phase 2 (history
 * sync and metrics, where GraphQL fetches PRs with reviews in far fewer requests than REST); no
 * phase 1 feature uses it yet.
 */
public class GitHubGraphQlClientFactory {

    private final HttpSyncGraphQlClient baseClient;
    private final InstallationTokenProvider tokens;

    public GitHubGraphQlClientFactory(HttpSyncGraphQlClient baseClient, InstallationTokenProvider tokens) {
        this.baseClient = baseClient;
        this.tokens = tokens;
    }

    /**
     * A client carrying a current installation token. Create one per unit of work rather than
     * keeping it: the token inside expires after an hour.
     */
    public HttpSyncGraphQlClient forInstallation(long installationId) {
        return baseClient.mutate()
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokens.tokenFor(installationId))
                .build();
    }
}
