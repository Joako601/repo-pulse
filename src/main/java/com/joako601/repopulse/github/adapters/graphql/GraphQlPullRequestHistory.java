package com.joako601.repopulse.github.adapters.graphql;

import com.joako601.repopulse.github.GitHubApiException;
import com.joako601.repopulse.github.application.PullRequestHistory;
import com.joako601.repopulse.github.domain.PullRequest;
import com.joako601.repopulse.github.domain.PullRequestReview;
import com.joako601.repopulse.github.domain.PullRequestState;
import com.joako601.repopulse.github.domain.ReviewState;
import com.joako601.repopulse.shared.ConventionalTitle;
import com.joako601.repopulse.shared.RepositoryRef;
import java.time.Instant;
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
 * Reads pull request history through GraphQL: one request returns a page of pull requests with their
 * reviews, which over REST would take one or two more requests per pull request.
 */
public class GraphQlPullRequestHistory implements PullRequestHistory {

    private static final Logger log = LoggerFactory.getLogger(GraphQlPullRequestHistory.class);
    private static final String BOT_SUFFIX = "[bot]";

    private final GitHubGraphQlClientFactory clients;

    public GraphQlPullRequestHistory(GitHubGraphQlClientFactory clients) {
        this.clients = clients;
    }

    @Override
    public Page fetch(RepositoryRef repository, long repositoryId, String cursor, int pageSize) {
        Map<String, Object> variables = new HashMap<>();
        variables.put("owner", repository.owner());
        variables.put("name", repository.name());
        variables.put("pageSize", pageSize);
        variables.put("cursor", cursor);

        ClientGraphQlResponse response = clients.forInstallation(repository.installationId())
                .documentName("pullRequestHistory")
                .variables(variables)
                .executeSync();
        ClientResponseField field = response.field("repository.pullRequests");
        if (field.getValue() == null) {
            throw new GitHubApiException(200, "GitHub GraphQL returned no pull requests for %s: %s"
                    .formatted(repository.fullName(), describe(response.getErrors())));
        }
        if (!response.getErrors().isEmpty()) {
            // Partial answer: keep what came rather than blocking the whole repository.
            log.warn("GitHub GraphQL answered partially for {}: {}", repository.fullName(), describe(response.getErrors()));
        }
        Connection connection = field.toEntity(Connection.class);
        return new Page(
                present(connection.nodes()).map(node -> toEntry(node, repositoryId)).toList(),
                connection.pageInfo().hasNextPage() ? connection.pageInfo().endCursor() : null);
    }

    private static Entry toEntry(PullRequestNode node, long repositoryId) {
        var pullRequest = new PullRequest(node.fullDatabaseId(), repositoryId, node.number(), node.title(),
                login(node.author()), PullRequestState.valueOf(node.state()), node.isDraft(),
                node.additions(), node.deletions(), node.changedFiles(), node.headRefOid(), node.baseRefName(),
                node.createdAt(), node.mergedAt(), node.closedAt(), node.updatedAt(),
                node.mergeCommit() == null ? null : node.mergeCommit().oid(),
                ConventionalTitle.announcesBreakingChange(node.title(), node.body()));
        Instant readyForReviewAt = node.timelineItems() == null ? null
                : present(node.timelineItems().nodes()).map(ReadyForReview::createdAt).findFirst().orElse(null);
        List<PullRequestReview> reviews = node.reviews() == null ? List.of()
                : present(node.reviews().nodes()).flatMap(review -> toReview(review, pullRequest.id())).toList();
        return new Entry(pullRequest, readyForReviewAt, reviews);
    }

    private static Stream<PullRequestReview> toReview(ReviewNode node, long pullRequestId) {
        if (node.submittedAt() == null) {
            return Stream.empty();
        }
        return ReviewState.of(node.state()).stream().map(state -> new PullRequestReview(node.fullDatabaseId(),
                pullRequestId, login(node.author()), isBot(node.author()), state, node.submittedAt()));
    }

    /** GraphQL drops the {@code [bot]} suffix that webhooks and REST include; restore it to match them. */
    private static String login(Actor actor) {
        if (actor == null) {
            return null;
        }
        return isBot(actor) && !actor.login().endsWith(BOT_SUFFIX) ? actor.login() + BOT_SUFFIX : actor.login();
    }

    private static boolean isBot(Actor actor) {
        return actor != null && "Bot".equals(actor.__typename());
    }

    private static <T> Stream<T> present(List<T> nodes) {
        return nodes == null ? Stream.empty() : nodes.stream().filter(Objects::nonNull);
    }

    private static String describe(List<ResponseError> errors) {
        return errors.isEmpty() ? "no error given"
                : String.join("; ", errors.stream().limit(3).map(ResponseError::getMessage).toList());
    }

    // Shape of the response to graphql-documents/pullRequestHistory.graphql

    record Connection(PageInfo pageInfo, List<PullRequestNode> nodes) {
    }

    record PageInfo(boolean hasNextPage, String endCursor) {
    }

    record PullRequestNode(long fullDatabaseId, int number, String title, String body, Actor author, String state, boolean isDraft,
            Integer additions, Integer deletions, Integer changedFiles, String headRefOid, String baseRefName,
            Instant createdAt, Instant updatedAt, Instant mergedAt, Instant closedAt, Commit mergeCommit,
            ReadyForReviewItems timelineItems, Reviews reviews) {
    }

    record Commit(String oid) {
    }

    record Actor(String __typename, String login) {
    }

    record ReadyForReviewItems(List<ReadyForReview> nodes) {
    }

    record ReadyForReview(Instant createdAt) {
    }

    record Reviews(List<ReviewNode> nodes) {
    }

    record ReviewNode(long fullDatabaseId, Actor author, String state, Instant submittedAt) {
    }
}
