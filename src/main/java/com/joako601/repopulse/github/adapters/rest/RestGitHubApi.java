package com.joako601.repopulse.github.adapters.rest;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.joako601.repopulse.github.GitHubApi;
import com.joako601.repopulse.github.GitHubApiException;
import com.joako601.repopulse.github.LabelInfo;
import com.joako601.repopulse.github.PullRequestSnapshot;
import com.joako601.repopulse.github.adapters.auth.InstallationTokenProvider;
import com.joako601.repopulse.shared.RepositoryRef;
import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * {@link GitHubApi} over the REST API with installation tokens.
 *
 * <p>If GitHub answers 401 (e.g. the installation token was revoked early) the cached token is
 * dropped and the call is retried once with a fresh one. GET requests carry the installation id as
 * a request attribute so the {@link ConditionalRequestInterceptor} can serve unchanged resources
 * from its ETag cache.
 */
public class RestGitHubApi implements GitHubApi {

    private static final Logger log = LoggerFactory.getLogger(RestGitHubApi.class);
    private static final Pattern NEXT_LINK = Pattern.compile("<([^>]+)>;\\s*rel=\"next\"");
    static final int MAX_PAGES = 20;

    private final RestClient restClient;
    private final InstallationTokenProvider tokens;
    private final URI apiUrl;

    public RestGitHubApi(RestClient restClient, InstallationTokenProvider tokens, URI apiUrl) {
        this.restClient = restClient;
        this.tokens = tokens;
        this.apiUrl = apiUrl;
    }

    @Override
    public PullRequestSnapshot getPullRequest(RepositoryRef repository, int number) {
        PullRequestResponse pr = call(repository, auth -> restClient.get()
                .uri("/repos/{owner}/{repo}/pulls/{number}", repository.owner(), repository.name(), number)
                .headers(auth)
                .attribute(ConditionalRequestInterceptor.INSTALLATION_ATTRIBUTE, repository.installationId())
                .retrieve()
                .body(PullRequestResponse.class));
        if (pr == null) {
            throw new GitHubApiException(0, "Empty pull request response");
        }
        List<String> labels = pr.labels() == null ? List.of() : pr.labels().stream().map(LabelResponse::name).toList();
        return new PullRequestSnapshot(pr.id(), pr.number(), pr.title(), pr.body(), pr.state(), pr.draft(),
                pr.additions(), pr.deletions(), labels, pr.updatedAt());
    }

    @Override
    public List<LabelInfo> listRepositoryLabels(RepositoryRef repository) {
        List<LabelInfo> labels = new ArrayList<>();
        URI next = null;
        for (int page = 1; page <= MAX_PAGES; page++) {
            URI pageUri = next;
            ResponseEntity<LabelResponse[]> response = call(repository, auth -> {
                RestClient.RequestHeadersSpec<?> spec = pageUri == null
                        ? restClient.get().uri("/repos/{owner}/{repo}/labels?per_page=100",
                                repository.owner(), repository.name())
                        : restClient.get().uri(pageUri);
                return spec.headers(auth)
                        .attribute(ConditionalRequestInterceptor.INSTALLATION_ATTRIBUTE, repository.installationId())
                        .retrieve()
                        .toEntity(LabelResponse[].class);
            });
            if (response.getBody() != null) {
                for (LabelResponse label : response.getBody()) {
                    labels.add(new LabelInfo(label.name(), label.color(), label.description()));
                }
            }
            next = nextPage(response.getHeaders());
            if (next == null) {
                return labels;
            }
        }
        log.warn("Stopped listing labels of {} after {} pages", repository.fullName(), MAX_PAGES);
        return labels;
    }

    @Override
    public void createLabel(RepositoryRef repository, LabelInfo label) {
        try {
            call(repository, auth -> restClient.post()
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
        call(repository, auth -> restClient.post()
                .uri("/repos/{owner}/{repo}/issues/{number}/labels", repository.owner(), repository.name(), issueNumber)
                .headers(auth)
                .body(Map.of("labels", List.copyOf(labels)))
                .retrieve()
                .toBodilessEntity());
    }

    @Override
    public void removeLabel(RepositoryRef repository, int issueNumber, String label) {
        try {
            // The label is a URI variable, so a name such as "size/XS" is sent encoded as size%2FXS.
            call(repository, auth -> restClient.delete()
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

    /** Runs a request with the installation's token; on 401 refreshes the token and retries once. */
    private <T> T call(RepositoryRef repository, Function<Consumer<HttpHeaders>, T> request) {
        long installationId = repository.installationId();
        try {
            return execute(installationId, request);
        } catch (GitHubApiException e) {
            if (e.statusCode() != 401) {
                throw e;
            }
            log.info("GitHub rejected the token for installation {}; retrying with a new one", installationId);
            tokens.invalidate(installationId);
            return execute(installationId, request);
        }
    }

    private <T> T execute(long installationId, Function<Consumer<HttpHeaders>, T> request) {
        String token = tokens.tokenFor(installationId);
        try {
            return request.apply(headers -> headers.setBearerAuth(token));
        } catch (GitHubApiException e) {
            throw e;
        } catch (RestClientException e) {
            throw new GitHubApiException(0, "GitHub request failed: " + e.getMessage(), e);
        }
    }

    /**
     * Follows {@code Link: <...>; rel="next"} only to the configured API origin, so a token is
     * never sent to another host.
     */
    URI nextPage(HttpHeaders headers) {
        String link = headers.getFirst(HttpHeaders.LINK);
        if (link == null) {
            return null;
        }
        Matcher matcher = NEXT_LINK.matcher(link);
        if (!matcher.find()) {
            return null;
        }
        URI next = URI.create(matcher.group(1));
        boolean sameOrigin = Objects.equals(next.getScheme(), apiUrl.getScheme())
                && Objects.equals(next.getHost(), apiUrl.getHost())
                && next.getPort() == apiUrl.getPort();
        if (!sameOrigin) {
            log.warn("Ignoring pagination link to a different origin: {}", next.getHost());
            return null;
        }
        return next;
    }

    record PullRequestResponse(long id, int number, String title, String body, String state, boolean draft,
            int additions, int deletions, List<LabelResponse> labels,
            @JsonProperty("updated_at") Instant updatedAt) {
    }

    record LabelResponse(String name, String color, String description) {
    }
}
