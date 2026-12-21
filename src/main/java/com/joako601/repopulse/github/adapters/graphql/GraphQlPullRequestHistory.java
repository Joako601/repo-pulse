package com.joako601.repopulse.github.adapters.graphql;

import static com.joako601.repopulse.github.adapters.graphql.Actor.isBot;
import static com.joako601.repopulse.github.adapters.graphql.Actor.login;
import static com.joako601.repopulse.github.adapters.graphql.GraphQlPages.present;

import com.joako601.repopulse.github.adapters.graphql.GraphQlPages.PageInfo;
import com.joako601.repopulse.github.application.PullRequestHistory;
import com.joako601.repopulse.github.domain.PullRequest;
import com.joako601.repopulse.github.domain.PullRequestReview;
import com.joako601.repopulse.github.domain.PullRequestState;
import com.joako601.repopulse.github.domain.ReviewState;
import com.joako601.repopulse.shared.ConventionalTitle;
import com.joako601.repopulse.shared.RepositoryRef;
import java.time.Instant;
import java.util.List;
import java.util.stream.Stream;

/**
 * Reads pull request history through GraphQL: one request returns a page of pull requests with their
 * reviews, which over REST would take one or two more requests per pull request.
 */
public class GraphQlPullRequestHistory implements PullRequestHistory {

    private final GitHubGraphQlClientFactory clients;

    public GraphQlPullRequestHistory(GitHubGraphQlClientFactory clients) {
        this.clients = clients;
    }

    @Override
    public Page fetch(RepositoryRef repository, long repositoryId, String cursor, int pageSize) {
        Connection connection = GraphQlPages.fetch(clients, "pullRequestHistory", "pullRequests", repository, cursor,
                pageSize, Connection.class);
        return new Page(
                present(connection.nodes()).map(node -> toEntry(node, repositoryId)).toList(),
                connection.pageInfo().nextCursor());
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

    // Shape of the response to graphql-documents/pullRequestHistory.graphql

    record Connection(PageInfo pageInfo, List<PullRequestNode> nodes) {
    }

    record PullRequestNode(long fullDatabaseId, int number, String title, String body, Actor author, String state, boolean isDraft,
            Integer additions, Integer deletions, Integer changedFiles, String headRefOid, String baseRefName,
            Instant createdAt, Instant updatedAt, Instant mergedAt, Instant closedAt, Commit mergeCommit,
            ReadyForReviewItems timelineItems, Reviews reviews) {
    }

    record Commit(String oid) {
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
