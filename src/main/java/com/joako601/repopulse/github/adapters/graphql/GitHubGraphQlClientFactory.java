package com.joako601.repopulse.github.adapters.graphql;

import com.joako601.repopulse.github.adapters.auth.InstallationTokenProvider;
import org.springframework.graphql.client.HttpSyncGraphQlClient;
import org.springframework.http.HttpHeaders;

/**
 * Hands out GraphQL clients authenticated as a given installation.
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
