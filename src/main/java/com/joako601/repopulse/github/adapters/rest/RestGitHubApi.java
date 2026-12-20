package com.joako601.repopulse.github.adapters.rest;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.joako601.repopulse.github.GitHubApi;
import com.joako601.repopulse.github.GitHubApiException;
import com.joako601.repopulse.github.LabelInfo;
import com.joako601.repopulse.github.PullRequestSnapshot;
import com.joako601.repopulse.shared.RepositoryRef;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * {@link GitHubApi} over the REST API.
 */
public class RestGitHubApi implements GitHubApi {

    private static final Logger log = LoggerFactory.getLogger(RestGitHubApi.class);
    static final int MAX_PAGES = 20;

    /** Pauses before each new attempt to add labels that GitHub does not know yet. */
    private static final Duration[] LABEL_RETRIES = { Duration.ofSeconds(1), Duration.ofSeconds(3) };

    private final InstallationRestClient client;
    private final Sleeper sleeper;

    public RestGitHubApi(InstallationRestClient client) {
        this(client, delay -> Thread.sleep(delay));
    }

    RestGitHubApi(InstallationRestClient client, Sleeper sleeper) {
        this.client = client;
        this.sleeper = sleeper;
    }

    @Override
    public PullRequestSnapshot getPullRequest(RepositoryRef repository, int number) {
        PullRequestResponse pr = client.get(repository.installationId(), PullRequestResponse.class,
                "/repos/{owner}/{repo}/pulls/{number}", repository.owner(), repository.name(), number);
        List<String> labels = pr.labels() == null ? List.of() : pr.labels().stream().map(LabelResponse::name).toList();
        return new PullRequestSnapshot(pr.id(), pr.number(), pr.title(), pr.body(), pr.state(), pr.draft(),
                pr.additions(), pr.deletions(), labels, pr.updatedAt());
    }

    @Override
    public List<LabelInfo> listRepositoryLabels(RepositoryRef repository) {
        var result = client.getPages(repository.installationId(), LabelResponse[].class, MAX_PAGES,
                "/repos/{owner}/{repo}/labels?per_page=100", repository.owner(), repository.name());
        if (result.truncated()) {
            log.warn("Stopped listing labels of {} after {} pages", repository.fullName(), MAX_PAGES);
        }
        return result.pages().stream().flatMap(Arrays::stream)
                .map(label -> new LabelInfo(label.name(), label.color(), label.description()))
                .toList();
    }

    @Override
    public void createLabel(RepositoryRef repository, LabelInfo label) {
        try {
            client.call(repository.installationId(), auth -> client.restClient().post()
                    .uri("/repos/{owner}/{repo}/labels", repository.owner(), repository.name())
                    .headers(auth)
                    .body(Map.of("name", label.name(),
                            "color", Objects.requireNonNullElse(label.color(), "ededed"),
                            "description", Objects.requireNonNullElse(label.description(), "")))
                    .retrieve()
                    .toBodilessEntity());
            log.info("Created label '{}' in {}", label.name(), repository.fullName());
        } catch (GitHubApiException e) {
            // Created in the meantime by another worker or a person: that is the desired state.
            if (e.statusCode() == 422 && e.getMessage().contains("already_exists")) {
                log.debug("Label '{}' already exists in {}", label.name(), repository.fullName());
                return;
            }
            throw e;
        }
    }

    @Override
    public void addLabels(RepositoryRef repository, int issueNumber, Collection<String> labels) {
        if (labels.isEmpty()) {
            return;
        }
        for (int attempt = 1; ; attempt++) {
            try {
                client.call(repository.installationId(), auth -> client.restClient().post()
                        .uri("/repos/{owner}/{repo}/issues/{number}/labels", repository.owner(), repository.name(),
                                issueNumber)
                        .headers(auth)
                        .body(Map.of("labels", List.copyOf(labels)))
                        .retrieve()
                        .toBodilessEntity());
                return;
            } catch (GitHubApiException e) {
                // A label created a moment ago can still be unknown here: GitHub answers 422 for a while.
                if (attempt == LABEL_RETRIES.length + 1 || !isUnknownLabel(e)) {
                    throw e;
                }
                log.debug("GitHub does not know a new label of {} yet; retrying", repository.fullName());
                pause(LABEL_RETRIES[attempt - 1]);
            }
        }
    }

    private static boolean isUnknownLabel(GitHubApiException e) {
        return e.statusCode() == 422 && e.getMessage().contains("\"resource\":\"Label\"");
    }

    private void pause(Duration delay) {
        try {
            sleeper.sleep(delay);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new GitHubApiException(0, "Interrupted while waiting to add labels", e);
        }
    }

    /** Waits between attempts; replaceable so tests do not wait. */
    @FunctionalInterface
    interface Sleeper {
        void sleep(Duration delay) throws InterruptedException;
    }

    @Override
    public void removeLabel(RepositoryRef repository, int issueNumber, String label) {
        try {
            // The label is a URI variable, so a name such as "size/XS" is sent encoded as size%2FXS.
            client.call(repository.installationId(), auth -> client.restClient().delete()
                    .uri("/repos/{owner}/{repo}/issues/{number}/labels/{label}",
                            repository.owner(), repository.name(), issueNumber, label)
                    .headers(auth)
                    .retrieve()
                    .toBodilessEntity());
        } catch (GitHubApiException e) {
            if (e.statusCode() == 404) {
                log.debug("Label '{}' was not on {}#{}", label, repository.fullName(), issueNumber);
                return;
            }
            throw e;
        }
    }

    record PullRequestResponse(long id, int number, String title, String body, String state, boolean draft,
            int additions, int deletions, List<LabelResponse> labels,
            @JsonProperty("updated_at") Instant updatedAt) {
    }

    record LabelResponse(String name, String color, String description) {
    }
}
