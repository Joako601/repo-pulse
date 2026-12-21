package com.joako601.repopulse.github.adapters.graphql;

import com.joako601.repopulse.github.GitHubApiException;
import com.joako601.repopulse.shared.RepositoryRef;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.graphql.ResponseError;
import org.springframework.graphql.client.ClientGraphQlResponse;
import org.springframework.graphql.client.ClientResponseField;

/**
 * Requests one page of a repository's connection, the same way for every history query.
 */
final class GraphQlPages {

    private static final Logger log = LoggerFactory.getLogger(GraphQlPages.class);

    private GraphQlPages() {
    }

    /**
     * @param connection field of {@code repository} to read
     * @throws GitHubApiException if the answer does not include it
     */
    static <T> T fetch(GitHubGraphQlClientFactory clients, String document, String connection,
            RepositoryRef repository, String cursor, int pageSize, Class<T> type) {
        Map<String, Object> variables = new HashMap<>();
        variables.put("owner", repository.owner());
        variables.put("name", repository.name());
        variables.put("pageSize", pageSize);
        variables.put("cursor", cursor);

        ClientGraphQlResponse response = clients.forInstallation(repository.installationId())
                .documentName(document)
                .variables(variables)
                .executeSync();
        ClientResponseField field = response.field("repository." + connection);
        if (field.getValue() == null) {
            throw new GitHubApiException(200, "GitHub GraphQL returned no %s for %s: %s"
                    .formatted(connection, repository.fullName(), describe(response.getErrors())));
        }
        if (!response.getErrors().isEmpty()) {
            // Partial answer: keep what came rather than blocking the whole repository.
            log.warn("GitHub GraphQL answered partially for {}: {}", repository.fullName(), describe(response.getErrors()));
        }
        return field.toEntity(type);
    }

    /** The nodes that came: GitHub returns null for those it could not load. */
    static <T> Stream<T> present(List<T> nodes) {
        return nodes == null ? Stream.empty() : nodes.stream().filter(Objects::nonNull);
    }

    static String describe(List<ResponseError> errors) {
        return errors.isEmpty() ? "no error given"
                : String.join("; ", errors.stream().limit(3).map(ResponseError::getMessage).toList());
    }

    record PageInfo(boolean hasNextPage, String endCursor) {

        String nextCursor() {
            return hasNextPage ? endCursor : null;
        }
    }
}
