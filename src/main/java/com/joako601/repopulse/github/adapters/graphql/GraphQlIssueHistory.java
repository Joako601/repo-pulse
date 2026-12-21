package com.joako601.repopulse.github.adapters.graphql;

import com.joako601.repopulse.github.adapters.graphql.GraphQlPages.PageInfo;
import com.joako601.repopulse.github.application.IssueHistory;
import com.joako601.repopulse.github.domain.Issue;
import com.joako601.repopulse.github.domain.IssueState;
import com.joako601.repopulse.shared.RepositoryRef;
import java.time.Instant;
import java.util.List;
import java.util.Locale;

/**
 * Reads issue history through GraphQL: one request returns a page of issues with their first comments.
 */
public class GraphQlIssueHistory implements IssueHistory {

    private final GitHubGraphQlClientFactory clients;

    public GraphQlIssueHistory(GitHubGraphQlClientFactory clients) {
        this.clients = clients;
    }

    @Override
    public Page fetch(RepositoryRef repository, long repositoryId, String cursor, int pageSize) {
        Connection connection = GraphQlPages.fetch(clients, "issueHistory", "issues", repository, cursor, pageSize,
                Connection.class);
        return new Page(GraphQlPages.present(connection.nodes()).map(node -> toIssue(node, repositoryId)).toList(),
                connection.pageInfo().nextCursor());
    }

    private static Issue toIssue(IssueNode node, long repositoryId) {
        // Webhooks report the reason in lower case.
        String stateReason = node.stateReason() == null ? null : node.stateReason().toLowerCase(Locale.ROOT);
        var issue = new Issue(node.fullDatabaseId(), repositoryId, node.number(), Actor.login(node.author()),
                Actor.isBot(node.author()), IssueState.of(node.state()), stateReason, node.createdAt(),
                node.closedAt(), null, node.updatedAt());
        List<CommentNode> comments = node.comments() == null ? null : node.comments().nodes();
        return GraphQlPages.present(comments)
                .filter(comment -> issue.isRespondedBy(Actor.login(comment.author()), Actor.isBot(comment.author())))
                .map(CommentNode::createdAt)
                .min(Instant::compareTo)
                .map(issue::withFirstResponseAt)
                .orElse(issue);
    }

    // Shape of the response to graphql-documents/issueHistory.graphql

    record Connection(PageInfo pageInfo, List<IssueNode> nodes) {
    }

    record IssueNode(long fullDatabaseId, int number, Actor author, String state, String stateReason, Instant createdAt,
            Instant updatedAt, Instant closedAt, Comments comments) {
    }

    record Comments(List<CommentNode> nodes) {
    }

    record CommentNode(Actor author, Instant createdAt) {
    }
}
