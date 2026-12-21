package com.joako601.repopulse.support;

import java.util.List;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Builds realistic (trimmed) GitHub webhook payloads for tests.
 */
public final class GitHubPayloads {

    public static final long INSTALLATION_ID = 4242L;
    public static final long REPOSITORY_ID = 1001L;
    public static final String OWNER = "octo-org";
    public static final String REPO = "hello-world";

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private GitHubPayloads() {
    }

    /** Pull request attributes; use {@link #pr()} and the {@code with*} methods. */
    public record Pr(long id, int number, String title, String body, int additions, int deletions,
            String state, boolean merged, List<String> labels, String updatedAt) {

        public Pr withTitle(String title) {
            return new Pr(id, number, title, body, additions, deletions, state, merged, labels, updatedAt);
        }

        public Pr withBody(String body) {
            return new Pr(id, number, title, body, additions, deletions, state, merged, labels, updatedAt);
        }

        public Pr withChanges(int additions, int deletions) {
            return new Pr(id, number, title, body, additions, deletions, state, merged, labels, updatedAt);
        }

        public Pr withLabels(String... labels) {
            return new Pr(id, number, title, body, additions, deletions, state, merged, List.of(labels), updatedAt);
        }

        public Pr withUpdatedAt(String updatedAt) {
            return new Pr(id, number, title, body, additions, deletions, state, merged, labels, updatedAt);
        }

        public Pr merged(String mergedAt) {
            return new Pr(id, number, title, body, additions, deletions, "closed", true, labels, mergedAt);
        }
    }

    public static Pr pr() {
        return new Pr(555_000_001L, 7, "feat(api): add pull request labels", "Adds labeling.", 20, 5,
                "open", false, List.of(), "2026-12-01T10:15:00Z");
    }

    public static String pullRequest(String action, Pr pr) {
        ObjectNode root = JSON.createObjectNode();
        root.put("action", action);
        root.put("number", pr.number());
        root.set("pull_request", pullRequestNode(pr));
        root.set("repository", repositoryNode());
        root.set("installation", JSON.createObjectNode().put("id", INSTALLATION_ID).put("node_id", "MDIz"));
        root.set("sender", JSON.createObjectNode().put("login", "octocat").put("id", 1));
        return JSON.writeValueAsString(root);
    }

    /**
     * A {@code pull_request_review} webhook. As in GitHub's real payload, its pull request has no
     * {@code merged}, {@code additions}, {@code deletions} or {@code changed_files}.
     */
    public static String review(String action, Pr pr, long reviewId, String reviewer, String userType, String state,
            String submittedAt) {
        ObjectNode root = JSON.createObjectNode();
        root.put("action", action);
        ObjectNode review = root.putObject("review");
        review.put("id", reviewId);
        review.put("body", "Review text that must not be stored");
        review.put("state", state);
        review.put("submitted_at", submittedAt);
        review.set("user", JSON.createObjectNode().put("login", reviewer).put("id", 2).put("type", userType));
        ObjectNode pullRequest = pullRequestNode(pr);
        pullRequest.remove(List.of("merged", "additions", "deletions", "changed_files"));
        root.set("pull_request", pullRequest);
        root.set("repository", repositoryNode());
        root.set("installation", JSON.createObjectNode().put("id", INSTALLATION_ID).put("node_id", "MDIz"));
        root.set("sender", JSON.createObjectNode().put("login", reviewer).put("id", 2));
        return JSON.writeValueAsString(root);
    }

    public static ObjectNode pullRequestNode(Pr pr) {
        ObjectNode node = JSON.createObjectNode();
        node.put("id", pr.id());
        node.put("number", pr.number());
        node.put("title", pr.title());
        node.put("body", pr.body());
        node.put("state", pr.state());
        node.put("draft", false);
        node.put("merged", pr.merged());
        node.put("created_at", "2026-12-01T10:00:00Z");
        node.put("updated_at", pr.updatedAt());
        if (pr.merged()) {
            node.put("merged_at", pr.updatedAt());
            node.put("closed_at", pr.updatedAt());
        } else {
            node.putNull("merged_at");
            node.putNull("closed_at");
        }
        // As on GitHub: present while open too, with the commit of a test merge.
        node.put("merge_commit_sha", "c".repeat(40));
        node.put("additions", pr.additions());
        node.put("deletions", pr.deletions());
        node.put("changed_files", 3);
        node.set("user", JSON.createObjectNode().put("login", "octocat").put("id", 1));
        node.set("head", JSON.createObjectNode().put("sha", "a".repeat(40)).put("ref", "feature/labels"));
        node.set("base", JSON.createObjectNode().put("sha", "b".repeat(40)).put("ref", "main"));
        ArrayNode labels = node.putArray("labels");
        pr.labels().forEach(name -> labels.add(JSON.createObjectNode().put("name", name)));
        return node;
    }

    public static ObjectNode repositoryNode() {
        ObjectNode repo = JSON.createObjectNode();
        repo.put("id", REPOSITORY_ID);
        repo.put("name", REPO);
        repo.put("full_name", OWNER + "/" + REPO);
        repo.put("private", true);
        repo.put("default_branch", "main");
        repo.set("owner", JSON.createObjectNode().put("login", OWNER).put("id", 99).put("type", "Organization"));
        return repo;
    }

    public static String installation(String action) {
        ObjectNode root = JSON.createObjectNode();
        root.put("action", action);
        ObjectNode installation = root.putObject("installation");
        installation.put("id", INSTALLATION_ID);
        installation.set("account", JSON.createObjectNode().put("login", OWNER).put("id", 99).put("type", "Organization"));
        ArrayNode repos = root.putArray("repositories");
        repos.add(JSON.createObjectNode().put("id", REPOSITORY_ID).put("name", REPO)
                .put("full_name", OWNER + "/" + REPO).put("private", true));
        root.set("sender", JSON.createObjectNode().put("login", "octocat").put("id", 1));
        return JSON.writeValueAsString(root);
    }

    /**
     * What GitHub sends when an installation goes from all repositories to only this one: the others are
     * gone, but {@code repositories_removed} is empty.
     */
    public static String limitedToThisRepository() {
        ObjectNode root = (ObjectNode) JSON.readTree(installation("added"));
        root.set("repositories_added", root.remove("repositories"));
        root.putArray("repositories_removed");
        root.put("repository_selection", "selected");
        return JSON.writeValueAsString(root);
    }

    /**
     * An {@code issues} webhook for issue #3, opened by octocat. Its title and text must never be stored.
     */
    public static String issue(String action, String state, String updatedAt) {
        ObjectNode root = JSON.createObjectNode();
        root.put("action", action);
        root.set("issue", issueNode(state, updatedAt));
        root.set("repository", repositoryNode());
        root.set("installation", JSON.createObjectNode().put("id", INSTALLATION_ID).put("node_id", "MDIz"));
        root.set("sender", JSON.createObjectNode().put("login", "octocat").put("id", 1));
        return JSON.writeValueAsString(root);
    }

    /** An {@code issue_comment} webhook on issue #3. */
    public static String issueComment(String action, long commentId, String author, String userType, String createdAt) {
        ObjectNode root = (ObjectNode) JSON.readTree(issue(action, "open", createdAt));
        ObjectNode comment = root.putObject("comment");
        comment.put("id", commentId);
        comment.put("body", "Comment text that must not be stored");
        comment.put("created_at", createdAt);
        comment.put("updated_at", createdAt);
        comment.set("user", JSON.createObjectNode().put("login", author).put("id", 2).put("type", userType));
        return JSON.writeValueAsString(root);
    }

    /** The same comment on a pull request: its issue has a {@code pull_request} field. */
    public static String pullRequestComment() {
        ObjectNode root = (ObjectNode) JSON.readTree(issueComment("created", 9, "hubot", "User", "2026-12-02T10:00:00Z"));
        ((ObjectNode) root.get("issue")).set("pull_request", JSON.createObjectNode().put("url", "https://example.test/pulls/3"));
        return JSON.writeValueAsString(root);
    }

    private static ObjectNode issueNode(String state, String updatedAt) {
        ObjectNode issue = JSON.createObjectNode();
        issue.put("id", 777_000_003L);
        issue.put("number", 3);
        issue.put("title", "Issue title that must not be stored");
        issue.put("body", "Issue text that must not be stored");
        issue.put("state", state);
        issue.put("created_at", "2026-12-01T10:00:00Z");
        issue.put("updated_at", updatedAt);
        if ("closed".equals(state)) {
            issue.put("closed_at", updatedAt);
            issue.put("state_reason", "completed");
        } else {
            issue.putNull("closed_at");
            issue.putNull("state_reason");
        }
        issue.set("user", JSON.createObjectNode().put("login", "octocat").put("id", 1).put("type", "User"));
        return issue;
    }

    public static String ping() {
        return """
                {"zen":"Keep it logically awesome.","hook_id":1,"hook":{"type":"App"}}""";
    }
}
