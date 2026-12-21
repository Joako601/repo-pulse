package com.joako601.repopulse.support;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Builds GraphQL responses to the pull request and issue history queries.
 */
public final class GraphQlHistory {

    private GraphQlHistory() {
    }

    /** A page of pull requests; {@code nextCursor} is null on the last one. */
    public static String page(String nextCursor, Pr... pullRequests) {
        var nodes = new ArrayList<String>();
        for (Pr pr : pullRequests) {
            nodes.add(pr.toJson());
        }
        return """
                {"data":{"repository":{"pullRequests":{
                  "pageInfo":{"hasNextPage":%s,"endCursor":%s},
                  "nodes":[%s]}}}}""".formatted(nextCursor != null, quoted(nextCursor), String.join(",", nodes));
    }

    /** A page of issues; {@code nextCursor} is null on the last one. */
    public static String issuePage(String nextCursor, IssueNode... issues) {
        return """
                {"data":{"repository":{"issues":{
                  "pageInfo":{"hasNextPage":%s,"endCursor":%s},
                  "nodes":[%s]}}}}""".formatted(nextCursor != null, quoted(nextCursor),
                Stream.of(issues).map(IssueNode::toJson).collect(Collectors.joining(",")));
    }

    public static String error(String type, String message) {
        return """
                {"data":null,"errors":[{"type":"%s","message":"%s"}]}""".formatted(type, message);
    }

    public static Pr openPr(int number, String createdAt, String updatedAt) {
        return new Pr(number, "OPEN", createdAt, updatedAt, null, null, List.of());
    }

    public static Pr mergedPr(int number, String createdAt, String mergedAt) {
        return new Pr(number, "MERGED", createdAt, mergedAt, mergedAt, null, List.of());
    }

    public static String review(long id, String type, String login, String state, String submittedAt) {
        return """
                {"fullDatabaseId":"%d","author":{"__typename":"%s","login":"%s"},"state":"%s","submittedAt":"%s"}"""
                .formatted(id, type, login, state, submittedAt);
    }

    /** Opened by the user octocat. */
    public static IssueNode openIssue(int number, String createdAt, String updatedAt) {
        return new IssueNode(number, actor("User", "octocat"), "OPEN", null, createdAt, updatedAt, null, List.of());
    }

    public static String comment(String actor, String createdAt) {
        return """
                {"author":%s,"createdAt":"%s"}""".formatted(actor, createdAt);
    }

    /** The login of a bot has no {@code [bot]} suffix in GraphQL. */
    public static String actor(String type, String login) {
        return """
                {"__typename":"%s","login":"%s"}""".formatted(type, login);
    }

    /** The id is 5000 + number, as a string like that of a pull request. */
    public record IssueNode(int number, String author, String state, String stateReason, String createdAt,
            String updatedAt, String closedAt, List<String> comments) {

        /** @param author see {@link #actor}, or "null" if the account was deleted */
        public IssueNode by(String author) {
            return new IssueNode(number, author, state, stateReason, createdAt, updatedAt, closedAt, comments);
        }

        public IssueNode closed(String stateReason, String closedAt) {
            return new IssueNode(number, author, "CLOSED", stateReason, createdAt, updatedAt, closedAt, comments);
        }

        public IssueNode withComments(String... comments) {
            return new IssueNode(number, author, state, stateReason, createdAt, updatedAt, closedAt, List.of(comments));
        }

        String toJson() {
            return """
                    {"fullDatabaseId":"%d","number":%d,"author":%s,"state":"%s","stateReason":%s,
                     "createdAt":"%s","updatedAt":"%s","closedAt":%s,"comments":{"nodes":[%s]}}"""
                    .formatted(5000 + number, number, author, state, quoted(stateReason), createdAt, updatedAt,
                            quoted(closedAt), String.join(",", comments));
        }
    }

    /** The id is 1000 + number, as a string: that is how GraphQL serializes BigInt. */
    public record Pr(int number, String state, String createdAt, String updatedAt, String mergedAt,
            String readyForReviewAt, List<String> reviews) {

        public Pr withReviews(String... reviews) {
            return new Pr(number, state, createdAt, updatedAt, mergedAt, readyForReviewAt, List.of(reviews));
        }

        public Pr readyAt(String readyForReviewAt) {
            return new Pr(number, state, createdAt, updatedAt, mergedAt, readyForReviewAt, reviews);
        }

        String toJson() {
            return """
                    {"fullDatabaseId":"%d","number":%d,"title":"feat: change %d","body":"BREAKING CHANGE: text that must not be stored",
                     "mergeCommit":%s,
                     "author":{"__typename":"User","login":"octocat"},"state":"%s","isDraft":false,
                     "additions":30,"deletions":12,"changedFiles":2,"headRefOid":"abc","baseRefName":"main",
                     "createdAt":"%s","updatedAt":"%s","mergedAt":%s,"closedAt":%s,
                     "timelineItems":{"nodes":[%s]},"reviews":{"nodes":[%s]}}"""
                    .formatted(1000 + number, number, number,
                            mergedAt == null ? "null" : "{\"oid\":\"merge-" + number + "\"}", state, createdAt, updatedAt, quoted(mergedAt),
                            quoted(mergedAt),
                            readyForReviewAt == null ? "" : "{\"createdAt\":\"" + readyForReviewAt + "\"}",
                            String.join(",", reviews));
        }
    }

    private static String quoted(String value) {
        return value == null ? "null" : "\"" + value + "\"";
    }
}
