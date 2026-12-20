package com.joako601.repopulse.changelog.application;

import com.joako601.repopulse.changelog.application.ChangelogService.Unreleased;
import com.joako601.repopulse.changelog.application.DraftStore.Task;
import com.joako601.repopulse.changelog.config.ReleaseProperties;
import com.joako601.repopulse.changelog.domain.ReleaseDraft;
import com.joako601.repopulse.changelog.domain.ReleaseNotes;
import com.joako601.repopulse.changelog.domain.SemanticVersion;
import com.joako601.repopulse.github.GitHubRateLimitedException;
import com.joako601.repopulse.github.GitHubReleases;
import com.joako601.repopulse.github.GitHubReleases.DraftContent;
import com.joako601.repopulse.github.GitHubReleases.Release;
import com.joako601.repopulse.github.PullRequestCatalog;
import com.joako601.repopulse.github.PullRequestCatalog.CatalogRepository;
import com.joako601.repopulse.github.PullRequestCatalog.ImportStatus;
import com.joako601.repopulse.github.PullRequestMerged;
import com.joako601.repopulse.shared.RepositoryRef;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Service;

/**
 * Use case: keep a draft release with the changes merged since the last version. People review and
 * publish it; this service never publishes, and never touches a release it did not create.
 *
 * <p>A merge only records that an update is due. Doing it a little later, one repository at a time,
 * turns several merges in a row into one update and rules out two workers creating two drafts.
 */
@Service
public class DraftReleaseService {

    private static final Logger log = LoggerFactory.getLogger(DraftReleaseService.class);

    private final DraftStore drafts;
    private final ChangelogService changelogs;
    private final PullRequestCatalog catalog;
    private final GitHubReleases releases;
    private final ReleaseProperties properties;
    private final Clock clock;

    public DraftReleaseService(DraftStore drafts, ChangelogService changelogs, PullRequestCatalog catalog,
            GitHubReleases releases, ReleaseProperties properties, Clock clock) {
        this.drafts = drafts;
        this.changelogs = changelogs;
        this.catalog = catalog;
        this.releases = releases;
        this.properties = properties;
        this.clock = clock;
    }

    @ApplicationModuleListener
    void on(PullRequestMerged event) {
        if (event.intoDefaultBranch() && properties.isEnabledFor(event.repository())) {
            Instant now = now();
            drafts.requestUpdate(event.repositoryId(), now, now.plus(properties.delay()));
        }
    }

    /**
     * @return {@code true} if an update was attempted (successfully or not), {@code false} if none was due
     */
    public boolean updateNext() {
        Instant now = now();
        Optional<Task> claimed = drafts.claimNext(now, now.plus(properties.lease()));
        claimed.ifPresent(this::process);
        return claimed.isPresent();
    }

    private void process(Task task) {
        try {
            Optional<CatalogRepository> repository = catalog.findRepository(task.repositoryId())
                    .filter(found -> properties.isEnabledFor(found.ref()));
            if (repository.isEmpty()) {
                log.info("Repository {} is no longer available or enabled; left its draft release as it is",
                        task.repositoryId());
                drafts.complete(task, task.releaseId());
            } else if (repository.get().importStatus() != ImportStatus.COMPLETE) {
                // Until then the changelog would miss pull requests.
                drafts.postpone(task, now().plus(properties.importCheckInterval()));
            } else {
                drafts.complete(task, update(task, repository.get()));
            }
        } catch (GitHubRateLimitedException e) {
            drafts.postpone(task, e.retryAfter());
            log.warn("Draft release of repository {} paused by the rate limit until {}", task.repositoryId(), e.retryAfter());
        } catch (RuntimeException e) {
            int failures = task.failures() + 1;
            Instant nextRunAt = now().plus(properties.backoff().delayAfter(failures));
            String message = e.getClass().getSimpleName() + ": " + e.getMessage();
            drafts.fail(task, nextRunAt, message);
            log.warn("Draft release of repository {} failed (attempt {}), retrying at {}: {}",
                    task.repositoryId(), failures, nextRunAt, message);
        }
    }

    /** @return id of the draft, or the previous one if there is nothing to release */
    private Long update(Task task, CatalogRepository repository) {
        RepositoryRef ref = repository.ref();
        Unreleased unreleased = changelogs.unreleased(repository);
        Optional<SemanticVersion> next = unreleased.changelog().nextVersion();
        if (next.isEmpty()) {
            return task.releaseId();
        }
        String notes = ReleaseNotes.markdown(unreleased.changelog());

        Optional<Release> current = findDraft(task, ref);
        if (current.isEmpty()) {
            requireLease(task);
            return releases.createDraft(ref, content(ReleaseDraft.create(next.get(), notes), unreleased.head())).id();
        }
        Release release = current.get();
        DraftContent before = new DraftContent(release.tagName(), release.name(), release.body(), release.targetCommit());
        new ReleaseDraft(release.tagName(), release.name(), release.body()).update(next.get(), notes)
                .map(draft -> content(draft, unreleased.head()))
                .filter(after -> !after.equals(before))
                .ifPresent(after -> {
                    requireLease(task);
                    releases.updateDraft(ref, release.id(), after);
                });
        return release.id();
    }

    /**
     * The known draft, unless it was published or deleted. Otherwise one this service created without
     * getting to record it, because it stopped right after or never received GitHub's answer.
     */
    private Optional<Release> findDraft(Task task, RepositoryRef repository) {
        return Optional.ofNullable(task.releaseId())
                .flatMap(id -> releases.findRelease(repository, id))
                .filter(Release::draft)
                .or(() -> releases.listRecentReleases(repository).stream()
                        .filter(release -> release.draft() && release.createdByApp()
                                && ReleaseDraft.hasGeneratedNotes(release.body()))
                        .findFirst());
    }

    /** Reading took so long that another worker may already be doing the same. */
    private void requireLease(Task task) {
        if (!now().isBefore(task.leaseUntil())) {
            throw new IllegalStateException("The update took longer than its lease");
        }
    }

    private static DraftContent content(ReleaseDraft draft, String targetCommit) {
        return new DraftContent(draft.tagName(), draft.name(), draft.body(), targetCommit);
    }

    /** In microseconds, the precision of PostgreSQL: lease and request are compared for equality. */
    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }
}
