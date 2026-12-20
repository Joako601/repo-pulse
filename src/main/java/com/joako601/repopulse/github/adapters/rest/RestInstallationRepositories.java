package com.joako601.repopulse.github.adapters.rest;

import com.joako601.repopulse.github.GitHubApiException;
import com.joako601.repopulse.github.application.InstallationRepositories;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * {@link InstallationRepositories} over the REST API.
 */
public class RestInstallationRepositories implements InstallationRepositories {

    private static final int MAX_PAGES = 100;

    private final InstallationRestClient client;

    public RestInstallationRepositories(InstallationRestClient client) {
        this.client = client;
    }

    @Override
    public Set<Long> accessibleTo(long installationId) {
        var result = client.getPages(installationId, RepositoriesResponse.class, MAX_PAGES,
                "/installation/repositories?per_page=100");
        if (result.truncated()) {
            throw new GitHubApiException(0, "Too many repositories to read in installation " + installationId);
        }
        return result.pages().stream().flatMap(page -> page.repositories().stream())
                .map(RepositoryResponse::id)
                .collect(Collectors.toSet());
    }

    record RepositoriesResponse(List<RepositoryResponse> repositories) {
    }

    record RepositoryResponse(long id) {
    }
}
