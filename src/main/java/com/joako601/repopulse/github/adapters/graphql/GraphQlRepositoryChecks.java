package com.joako601.repopulse.github.adapters.graphql;

import com.joako601.repopulse.github.GitHubApiException;
import com.joako601.repopulse.github.RepositoryChecks;
import com.joako601.repopulse.shared.RepositoryRef;
import java.util.List;
import java.util.Map;
import org.springframework.graphql.client.ClientGraphQlResponse;
import org.springframework.graphql.client.ClientResponseField;
import org.springframework.graphql.client.GraphQlClientException;
import org.springframework.web.client.RestClientException;

/**
 * Reads the combined state of checks and statuses, which GitHub only offers through GraphQL: over REST
 * it would take two requests per commit.
 */
public class GraphQlRepositoryChecks implements RepositoryChecks {

    private final GitHubGraphQlClientFactory clients;

    public GraphQlRepositoryChecks(GitHubGraphQlClientFactory clients) {
        this.clients = clients;
    }

    @Override
    public Checks current(RepositoryRef repository) {
        ClientGraphQlResponse response = execute(repository);
        // Unlike in an import, a partial answer is no use: a missing state would look like no checks at all.
        if (!response.getErrors().isEmpty()) {
            throw new GitHubApiException(isForbidden(response) ? 403 : 200, "GitHub GraphQL could not read the checks of %s: %s"
                    .formatted(repository.fullName(), GraphQlPages.describe(response.getErrors())));
        }
        ClientResponseField field = response.field("repository");
        if (field.getValue() == null) {
            throw new GitHubApiException(200, "GitHub GraphQL returned no repository for " + repository.fullName());
        }
        RepositoryNode node = field.toEntity(RepositoryNode.class);
        return new Checks(
                node.defaultBranchRef() == null || node.defaultBranchRef().target() == null ? CheckState.NONE
                        : state(node.defaultBranchRef().target().statusCheckRollup()),
                GraphQlPages.present(node.pullRequests().nodes())
                        .map(pr -> new PullRequestChecks(pr.number(), state(pr.statusCheckRollup())))
                        .toList(),
                node.pullRequests().totalCount());
    }

    private ClientGraphQlResponse execute(RepositoryRef repository) {
        try {
            return clients.forInstallation(repository.installationId())
                    .documentName("repositoryChecks")
                    .variables(Map.of("owner", repository.owner(), "name", repository.name()))
                    .executeSync();
        } catch (GraphQlClientException | RestClientException e) {
            throw new GitHubApiException(0, "GitHub GraphQL request failed: " + e.getMessage(), e);
        }
    }

    /** GitHub adds a {@code type} to its errors, outside the standard fields that the client exposes. */
    private static boolean isForbidden(ClientGraphQlResponse response) {
        return response.toMap().get("errors") instanceof List<?> errors && errors.stream()
                .anyMatch(error -> error instanceof Map<?, ?> fields && "FORBIDDEN".equals(fields.get("type")));
    }

    private static CheckState state(Rollup rollup) {
        if (rollup == null) {
            return CheckState.NONE;
        }
        return switch (rollup.state()) {
            case "SUCCESS" -> CheckState.SUCCESS;
            case "FAILURE", "ERROR" -> CheckState.FAILURE;
            default -> CheckState.PENDING; // PENDING, or EXPECTED: a required one that has not reported yet
        };
    }

    // Shape of the response to graphql-documents/repositoryChecks.graphql

    record RepositoryNode(BranchRef defaultBranchRef, PullRequests pullRequests) {
    }

    record BranchRef(CommitNode target) {
    }

    record CommitNode(Rollup statusCheckRollup) {
    }

    record PullRequests(int totalCount, List<PullRequestNode> nodes) {
    }

    record PullRequestNode(int number, Rollup statusCheckRollup) {
    }

    record Rollup(String state) {
    }
}
