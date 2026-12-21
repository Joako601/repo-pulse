package com.joako601.repopulse.github;

import com.joako601.repopulse.shared.RepositoryRef;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Public port for what changelogs need from GitHub: tags, commits and draft releases. It requires the
 * App's "Contents" permission. Nothing here can publish a release.
 *
 * <p>All methods throw {@link GitHubApiException} (or {@link GitHubRateLimitedException}) on failure.
 */
public interface GitHubReleases {

    String defaultBranch(RepositoryRef repository);

    /** SHA of the last commit of the branch. */
    String headCommit(RepositoryRef repository, String branch);

    Instant commitDate(RepositoryRef repository, String sha);

    List<Tag> listTags(RepositoryRef repository);

    /** Commits reachable from {@code head} but not from {@code base}, oldest first. */
    List<Commit> commitsBetween(RepositoryRef repository, String base, String head);

    Optional<Release> findRelease(RepositoryRef repository, long releaseId);

    /** The most recent releases, drafts included. */
    List<Release> listRecentReleases(RepositoryRef repository);

    Release createDraft(RepositoryRef repository, DraftContent content);

    /** Changes the content of a release that must still be a draft; it stays one. */
    Release updateDraft(RepositoryRef repository, long releaseId, DraftContent content);

    record Tag(String name, String commitSha) {
    }

    record Commit(String sha, List<String> parents) {
    }

    /**
     * @param publishedAt  null while it is a draft
     * @param targetCommit commit or branch to tag when the release is published
     * @param createdByApp whether an App created it, rather than a person
     */
    record Release(long id, String tagName, String name, String body, String targetCommit, boolean draft,
            boolean createdByApp, Instant publishedAt) {
    }

    record DraftContent(String tagName, String name, String body, String targetCommit) {
    }
}
