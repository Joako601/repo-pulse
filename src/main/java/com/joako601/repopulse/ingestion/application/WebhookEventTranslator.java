package com.joako601.repopulse.ingestion.application;

import com.joako601.repopulse.ingestion.domain.InboxEvent;
import com.joako601.repopulse.ingestion.events.InstallationWebhookReceived;
import com.joako601.repopulse.ingestion.events.InstallationWebhookReceived.Account;
import com.joako601.repopulse.ingestion.events.InstallationWebhookReceived.RepositorySummary;
import com.joako601.repopulse.ingestion.events.IssueCommentWebhookReceived;
import com.joako601.repopulse.ingestion.events.IssueCommentWebhookReceived.Comment;
import com.joako601.repopulse.ingestion.events.IssueInfo;
import com.joako601.repopulse.ingestion.events.IssueWebhookReceived;
import com.joako601.repopulse.ingestion.events.PullRequestInfo;
import com.joako601.repopulse.ingestion.events.PullRequestReviewWebhookReceived;
import com.joako601.repopulse.ingestion.events.PullRequestReviewWebhookReceived.Review;
import com.joako601.repopulse.ingestion.events.PullRequestWebhookReceived;
import com.joako601.repopulse.ingestion.events.RepositoryInfo;
import com.joako601.repopulse.shared.ConventionalTitle;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Translates raw GitHub webhook JSON into the module's public domain events. This is the only place
 * that knows GitHub's payload shapes; everything downstream works with typed events.
 */
@Component
public class WebhookEventTranslator {

    private final JsonMapper jsonMapper;

    public WebhookEventTranslator(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    /**
     * @return the domain event, or empty for event types this service does not handle
     * @throws InvalidWebhookPayloadException if a handled event lacks required fields
     */
    public Optional<Object> translate(InboxEvent event) {
        return switch (event.eventType()) {
            case "pull_request" -> Optional.of(pullRequest(event, read(event)));
            case "pull_request_review" -> Optional.of(pullRequestReview(event, read(event)));
            case "issues" -> Optional.of(issue(event, read(event)));
            case "issue_comment" -> issueComment(event, read(event));
            case "installation" -> Optional.of(installation(event, read(event)));
            case "installation_repositories" -> Optional.of(installationRepositories(event, read(event)));
            default -> Optional.empty();
        };
    }

    private JsonNode read(InboxEvent event) {
        try {
            return jsonMapper.readTree(event.payloadJson());
        } catch (JacksonException e) {
            throw new InvalidWebhookPayloadException("Stored payload is not valid JSON", e);
        }
    }

    private PullRequestWebhookReceived pullRequest(InboxEvent event, JsonNode root) {
        PullRequestInfo pullRequest = pullRequestInfo(required(root, "pull_request"));
        return new PullRequestWebhookReceived(
                event.deliveryId(), requiredText(root, "action"), installationId(root),
                repository(required(root, "repository")), pullRequest);
    }

    private PullRequestReviewWebhookReceived pullRequestReview(InboxEvent event, JsonNode root) {
        JsonNode review = required(root, "review");
        return new PullRequestReviewWebhookReceived(
                event.deliveryId(), requiredText(root, "action"), installationId(root),
                repository(required(root, "repository")), pullRequestInfo(required(root, "pull_request")),
                new Review(
                        requiredLong(review, "id"),
                        text(review.path("user"), "login"),
                        isBot(review.path("user")),
                        requiredText(review, "state"),
                        requiredInstant(review, "submitted_at")));
    }

    private static PullRequestInfo pullRequestInfo(JsonNode pr) {
        boolean merged = pr.path("merged").asBoolean(false) || text(pr, "merged_at") != null;
        return new PullRequestInfo(
                requiredLong(pr, "id"),
                (int) requiredLong(pr, "number"),
                requiredText(pr, "title"),
                text(pr.path("user"), "login"),
                requiredText(pr, "state"),
                pr.path("draft").asBoolean(false),
                merged,
                integer(pr, "additions"),
                integer(pr, "deletions"),
                integer(pr, "changed_files"),
                text(pr.path("head"), "sha"),
                text(pr.path("base"), "ref"),
                labels(pr),
                requiredInstant(pr, "created_at"),
                requiredInstant(pr, "updated_at"),
                instant(pr, "merged_at"),
                instant(pr, "closed_at"),
                ConventionalTitle.announcesBreakingChange(text(pr, "title"), text(pr, "body")),
                // While open, GitHub reports here a temporary commit that only tests the merge.
                merged ? text(pr, "merge_commit_sha") : null);
    }

    private IssueWebhookReceived issue(InboxEvent event, JsonNode root) {
        return new IssueWebhookReceived(event.deliveryId(), requiredText(root, "action"), installationId(root),
                repository(required(root, "repository")), issueInfo(required(root, "issue")));
    }

    /** Empty for comments on pull requests, which GitHub also reports as issue comments. */
    private Optional<Object> issueComment(InboxEvent event, JsonNode root) {
        JsonNode issue = required(root, "issue");
        if (!issue.path("pull_request").isMissingNode()) {
            return Optional.empty();
        }
        JsonNode comment = required(root, "comment");
        return Optional.of(new IssueCommentWebhookReceived(event.deliveryId(), requiredText(root, "action"),
                installationId(root), repository(required(root, "repository")), issueInfo(issue),
                new Comment(requiredLong(comment, "id"), text(comment.path("user"), "login"),
                        isBot(comment.path("user")), requiredInstant(comment, "created_at"))));
    }

    private static IssueInfo issueInfo(JsonNode issue) {
        return new IssueInfo(
                requiredLong(issue, "id"),
                (int) requiredLong(issue, "number"),
                text(issue.path("user"), "login"),
                isBot(issue.path("user")),
                requiredText(issue, "state"),
                text(issue, "state_reason"),
                requiredInstant(issue, "created_at"),
                requiredInstant(issue, "updated_at"),
                instant(issue, "closed_at"));
    }

    private static boolean isBot(JsonNode user) {
        return "Bot".equals(text(user, "type"));
    }

    private InstallationWebhookReceived installation(InboxEvent event, JsonNode root) {
        return new InstallationWebhookReceived(
                event.deliveryId(), requiredText(root, "action"), installationId(root),
                account(root), repositories(root.path("repositories")), List.of());
    }

    private InstallationWebhookReceived installationRepositories(InboxEvent event, JsonNode root) {
        return new InstallationWebhookReceived(
                event.deliveryId(), requiredText(root, "action"), installationId(root),
                account(root),
                repositories(root.path("repositories_added")),
                repositories(root.path("repositories_removed")));
    }

    private static long installationId(JsonNode root) {
        return requiredLong(required(root, "installation"), "id");
    }

    private static Account account(JsonNode root) {
        JsonNode account = root.path("installation").path("account");
        if (account.isMissingNode() || account.isNull()) {
            return null;
        }
        return new Account(requiredLong(account, "id"), requiredText(account, "login"), text(account, "type"));
    }

    private static RepositoryInfo repository(JsonNode repo) {
        return new RepositoryInfo(
                requiredLong(repo, "id"),
                requiredText(required(repo, "owner"), "login"),
                requiredText(repo, "name"),
                requiredText(repo, "full_name"),
                repo.path("private").asBoolean(false),
                text(repo, "default_branch"));
    }

    private static List<RepositorySummary> repositories(JsonNode array) {
        List<RepositorySummary> result = new ArrayList<>();
        if (array.isArray()) {
            for (JsonNode repo : array) {
                result.add(new RepositorySummary(
                        requiredLong(repo, "id"), requiredText(repo, "full_name"), repo.path("private").asBoolean(false)));
            }
        }
        return result;
    }

    private static List<String> labels(JsonNode pr) {
        List<String> labels = new ArrayList<>();
        for (JsonNode label : pr.path("labels")) {
            label.path("name").stringValueOpt().ifPresent(labels::add);
        }
        return labels;
    }

    private static JsonNode required(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (value.isMissingNode() || value.isNull()) {
            throw new InvalidWebhookPayloadException("Missing required field '" + field + "'");
        }
        return value;
    }

    private static String requiredText(JsonNode node, String field) {
        return required(node, field).stringValueOpt()
                .orElseThrow(() -> new InvalidWebhookPayloadException("Field '" + field + "' must be a string"));
    }

    private static long requiredLong(JsonNode node, String field) {
        JsonNode value = required(node, field);
        if (!value.isIntegralNumber()) {
            throw new InvalidWebhookPayloadException("Field '" + field + "' must be an integer");
        }
        return value.longValue();
    }

    private static String text(JsonNode node, String field) {
        return node.path(field).stringValueOpt().orElse(null);
    }

    private static Integer integer(JsonNode node, String field) {
        OptionalInt value = node.path(field).intValueOpt();
        return value.isPresent() ? value.getAsInt() : null;
    }

    private static Instant requiredInstant(JsonNode node, String field) {
        return parseInstant(requiredText(node, field), field);
    }

    private static Instant instant(JsonNode node, String field) {
        String value = text(node, field);
        return value == null ? null : parseInstant(value, field);
    }

    private static Instant parseInstant(String value, String field) {
        try {
            return Instant.parse(value);
        } catch (DateTimeParseException e) {
            throw new InvalidWebhookPayloadException("Field '" + field + "' is not an ISO-8601 instant", e);
        }
    }
}
