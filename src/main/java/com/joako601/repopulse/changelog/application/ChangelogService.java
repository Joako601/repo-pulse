package com.joako601.repopulse.changelog.application;

import com.joako601.repopulse.changelog.ReleaseProgress;
import com.joako601.repopulse.changelog.domain.Changelog;
import com.joako601.repopulse.changelog.domain.Changelog.Commit;
import com.joako601.repopulse.changelog.domain.Changelog.MergedPullRequest;
import com.joako601.repopulse.changelog.domain.SemanticVersion;
import com.joako601.repopulse.github.GitHubReleases;
import com.joako601.repopulse.github.GitHubReleases.Release;
import com.joako601.repopulse.github.GitHubReleases.Tag;
import com.joako601.repopulse.github.PullRequestCatalog;
import com.joako601.repopulse.github.PullRequestCatalog.CatalogRepository;
import com.joako601.repopulse.github.PullRequestCatalog.ImportStatus;
import com.joako601.repopulse.shared.RepositoryRef;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * Use case: what has been merged into the main branch since the last version.
 *
 * <p>The last version is the highest one among the tags, so it works with or without GitHub releases.
 * The commits between it and the main branch decide which pull requests are included, rather than
 * dates, which are ambiguous for those merged around the time of a release.
 */
@Service
public class ChangelogService implements ReleaseProgress {

    private final GitHubReleases releases;
    private final PullRequestCatalog catalog;

    public ChangelogService(GitHubReleases releases, PullRequestCatalog catalog) {
        this.releases = releases;
        this.catalog = catalog;
    }

    /** @throws RepositoryNotFoundException if the App has no access to the repository */
    public Unreleased unreleased(String owner, String name) {
        return unreleased(catalog.findRepository(owner, name)
                .orElseThrow(() -> new RepositoryNotFoundException(owner, name)));
    }

    Unreleased unreleased(CatalogRepository repository) {
        return read(repository).unreleased();
    }

    @Override
    public Progress of(CatalogRepository repository) {
        Reading reading = read(repository);
        Changelog changelog = reading.unreleased().changelog();
        int changes = changelog.changes().size()
                + (changelog.unlinkedCommits() == null ? 0 : changelog.unlinkedCommits());
        return reading.last()
                .map(last -> new Progress(last.tag(), changes == 0 ? null : releasedAt(repository.ref(), last), changes))
                .orElseGet(() -> new Progress(null, null, changes));
    }

    /** When its release was published or, if the version is just a tag, the date of its commit. */
    private Instant releasedAt(RepositoryRef repository, TaggedVersion version) {
        return releases.listRecentReleases(repository).stream()
                .filter(release -> version.tag().equals(release.tagName()) && release.publishedAt() != null)
                .map(Release::publishedAt)
                .findFirst()
                .orElseGet(() -> releases.commitDate(repository, version.commit()));
    }

    private Reading read(CatalogRepository repository) {
        RepositoryRef ref = repository.ref();
        String branch = releases.defaultBranch(ref);
        // Before the head: one merged between both reads is then left for the next time, instead of
        // appearing in notes whose commit does not include it.
        List<MergedPullRequest> merged = catalog.findMergedPullRequests(repository.id(), branch).stream()
                .map(pr -> new MergedPullRequest(pr.number(), pr.title(), pr.breakingChange(), pr.mergeCommitSha()))
                .toList();
        String head = releases.headCommit(ref, branch);

        Optional<TaggedVersion> lastVersion = lastVersion(ref);
        Changelog changelog = lastVersion
                .map(last -> {
                    List<Commit> commits = last.commit().equals(head) ? List.of()
                            : releases.commitsBetween(ref, last.commit(), head).stream()
                                    .map(commit -> new Commit(commit.sha(), commit.parents()))
                                    .toList();
                    return Changelog.since(last.version(), head, commits, merged);
                })
                .orElseGet(() -> Changelog.first(merged));
        return new Reading(lastVersion,
                new Unreleased(ref, head, changelog, repository.importStatus() == ImportStatus.COMPLETE));
    }

    private Optional<TaggedVersion> lastVersion(RepositoryRef repository) {
        return releases.listTags(repository).stream()
                .flatMap(tag -> TaggedVersion.of(tag).stream())
                .max(Comparator.comparing(TaggedVersion::version));
    }

    /** @param last the version that the unreleased changes follow */
    private record Reading(Optional<TaggedVersion> last, Unreleased unreleased) {
    }

    private record TaggedVersion(String tag, SemanticVersion version, String commit) {

        static Optional<TaggedVersion> of(Tag tag) {
            return SemanticVersion.parse(tag.name()).map(version -> new TaggedVersion(tag.name(), version, tag.commitSha()));
        }
    }

    /**
     * @param head            last commit of the main branch, which the changelog reaches
     * @param historyComplete whether the import of past pull requests has finished
     */
    public record Unreleased(RepositoryRef repository, String head, Changelog changelog, boolean historyComplete) {
    }
}
