package com.joako601.repopulse.github.adapters.rest;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.joako601.repopulse.github.GitHubApiException;
import com.joako601.repopulse.github.GitHubReleases;
import com.joako601.repopulse.shared.RepositoryRef;
import java.time.Instant;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * {@link GitHubReleases} over the REST API.
 */
public class RestGitHubReleases implements GitHubReleases {

    private static final Logger log = LoggerFactory.getLogger(RestGitHubReleases.class);
    static final int MAX_PAGES = 50;

    private final InstallationRestClient client;

    public RestGitHubReleases(InstallationRestClient client) {
        this.client = client;
    }

    @Override
    public String defaultBranch(RepositoryRef repository) {
        return client.get(repository.installationId(), RepositoryResponse.class, "/repos/{owner}/{repo}",
                repository.owner(), repository.name()).defaultBranch();
    }

    @Override
    public String headCommit(RepositoryRef repository, String branch) {
        return client.get(repository.installationId(), BranchResponse.class, "/repos/{owner}/{repo}/branches/{branch}",
                repository.owner(), repository.name(), branch).commit().sha();
    }

    @Override
    public Instant commitDate(RepositoryRef repository, String sha) {
        return client.get(repository.installationId(), CommitDetailResponse.class, "/repos/{owner}/{repo}/commits/{sha}",
                repository.owner(), repository.name(), sha).commit().committer().date();
    }

    @Override
    public List<Tag> listTags(RepositoryRef repository) {
        var result = client.getPages(repository.installationId(), TagResponse[].class, MAX_PAGES,
                "/repos/{owner}/{repo}/tags?per_page=100", repository.owner(), repository.name());
        requireComplete(result, "tags", repository);
        return result.pages().stream().flatMap(Arrays::stream)
                .map(tag -> new Tag(tag.name(), tag.commit().sha()))
                .toList();
    }

    @Override
    public List<Commit> commitsBetween(RepositoryRef repository, String base, String head) {
        var result = client.getPages(repository.installationId(), ComparisonResponse.class, MAX_PAGES,
                "/repos/{owner}/{repo}/compare/{base}...{head}?per_page=100",
                repository.owner(), repository.name(), base, head);
        requireComplete(result, "commits", repository);
        return result.pages().stream().flatMap(page -> page.commits().stream())
                .map(commit -> new Commit(commit.sha(), commit.parents().stream().map(CommitRef::sha).toList()))
                .toList();
    }

    /** A partial answer would silently produce a wrong changelog. */
    private static void requireComplete(InstallationRestClient.Pages<?> result, String what, RepositoryRef repository) {
        if (result.truncated()) {
            throw new GitHubApiException(0, "Too many " + what + " to read in " + repository.fullName());
        }
    }

    @Override
    public Optional<Release> findRelease(RepositoryRef repository, long releaseId) {
        try {
            return Optional.of(client.get(repository.installationId(), ReleaseResponse.class, "/repos/{owner}/{repo}/releases/{id}",
                    repository.owner(), repository.name(), releaseId).toRelease());
        } catch (GitHubApiException e) {
            if (e.statusCode() == 404) {
                return Optional.empty();
            }
            throw e;
        }
    }

    @Override
    public List<Release> listRecentReleases(RepositoryRef repository) {
        return Arrays.stream(client.get(repository.installationId(), ReleaseResponse[].class,
                        "/repos/{owner}/{repo}/releases?per_page=100", repository.owner(), repository.name()))
                .map(ReleaseResponse::toRelease)
                .toList();
    }

    @Override
    public Release createDraft(RepositoryRef repository, DraftContent content) {
        Release created = client.call(repository.installationId(), auth -> client.restClient().post()
                .uri("/repos/{owner}/{repo}/releases", repository.owner(), repository.name())
                .headers(auth)
                .body(draftBody(content))
                .retrieve()
                .requiredBody(ReleaseResponse.class)).toRelease();
        log.info("Created draft release {} in {}", created.tagName(), repository.fullName());
        return created;
    }

    @Override
    public Release updateDraft(RepositoryRef repository, long releaseId, DraftContent content) {
        Release updated = client.call(repository.installationId(), auth -> client.restClient().patch()
                .uri("/repos/{owner}/{repo}/releases/{id}", repository.owner(), repository.name(), releaseId)
                .headers(auth)
                // Without "draft": if someone is publishing the release right now, sending true would
                // turn it back into a draft.
                .body(body(content))
                .retrieve()
                .requiredBody(ReleaseResponse.class)).toRelease();
        log.info("Updated draft release {} in {}", updated.tagName(), repository.fullName());
        return updated;
    }

    private static Map<String, Object> body(DraftContent content) {
        return Map.of("tag_name", content.tagName(), "name", Objects.requireNonNullElse(content.name(), ""),
                "body", content.body(),
                "target_commitish", content.targetCommit());
    }

    private static Map<String, Object> draftBody(DraftContent content) {
        Map<String, Object> body = new HashMap<>(body(content));
        body.put("draft", true);
        return body;
    }

    record RepositoryResponse(@JsonProperty("default_branch") String defaultBranch) {
    }

    record BranchResponse(CommitRef commit) {
    }

    record CommitRef(String sha) {
    }

    record CommitDetailResponse(GitCommit commit) {
    }

    record GitCommit(Signature committer) {
    }

    record Signature(Instant date) {
    }

    record TagResponse(String name, CommitRef commit) {
    }

    record ComparisonResponse(List<CommitResponse> commits) {
    }

    record CommitResponse(String sha, List<CommitRef> parents) {
    }

    record ReleaseResponse(long id, @JsonProperty("tag_name") String tagName, String name, String body,
            @JsonProperty("target_commitish") String targetCommitish, boolean draft, Author author,
            @JsonProperty("published_at") Instant publishedAt) {

        Release toRelease() {
            return new Release(id, tagName, name, body, targetCommitish, draft,
                    author != null && "Bot".equals(author.type()), publishedAt);
        }
    }

    record Author(String type) {
    }
}
