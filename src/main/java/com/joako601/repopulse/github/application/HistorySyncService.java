package com.joako601.repopulse.github.application;

import com.joako601.repopulse.github.GitHubRateLimitedException;
import com.joako601.repopulse.github.application.HistorySyncStore.Task;
import com.joako601.repopulse.github.application.PullRequestHistory.Entry;
import com.joako601.repopulse.github.config.HistorySyncProperties;
import com.joako601.repopulse.github.domain.Issue;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Use case: import the pull request and issue history of every repository, one page at a time, and read
 * complete repositories again periodically to recover changes whose webhook never arrived.
 *
 * <p>A page is claimed, fetched without any transaction open, and stored together with the position of
 * the next one, so an interrupted import continues where it was. Nothing is published as an event:
 * importing must not trigger reactions such as labeling old pull requests.
 */
@Service
public class HistorySyncService {

    private static final Logger log = LoggerFactory.getLogger(HistorySyncService.class);
    private static final int MIN_PAGE_SIZE = 5;
    /** After this many failures in a row the pass starts over, in case its cursor stopped being valid. */
    private static final int FAILURES_BEFORE_RESTART = 5;

    private final HistorySyncStore syncStore;
    private final CatalogStore catalog;
    private final PullRequestHistory pullRequests;
    private final IssueHistory issues;
    private final TransactionTemplate transactionTemplate;
    private final HistorySyncProperties properties;
    private final Clock clock;

    public HistorySyncService(HistorySyncStore syncStore, CatalogStore catalog, PullRequestHistory pullRequests,
            IssueHistory issues, TransactionTemplate transactionTemplate, HistorySyncProperties properties, Clock clock) {
        this.syncStore = syncStore;
        this.catalog = catalog;
        this.pullRequests = pullRequests;
        this.issues = issues;
        this.transactionTemplate = transactionTemplate;
        this.properties = properties;
        this.clock = clock;
    }

    public void enqueueNewRepositories() {
        Instant now = now();
        int added = syncStore.enqueueNewRepositories(now, now.minus(properties.window()));
        if (added > 0) {
            log.info("Scheduled {} history imports", added);
        }
    }

    /**
     * @return {@code true} if a page was attempted (successfully or not), {@code false} if none was due
     */
    public boolean syncNextPage() {
        Instant now = now();
        Optional<Task> claimed = syncStore.claimNext(now, now.plus(properties.lease()));
        claimed.ifPresent(this::sync);
        return claimed.isPresent();
    }

    private void sync(Task task) {
        try {
            switch (task.kind()) {
                case PULL_REQUESTS -> {
                    var page = pullRequests.fetch(task.repository(), task.repositoryId(), task.cursor(), pageSize(task));
                    store(task, page.entries(), page.nextCursor(), entry -> entry.pullRequest().gitHubUpdatedAt(),
                            this::store);
                }
                case ISSUES -> {
                    var page = issues.fetch(task.repository(), task.repositoryId(), task.cursor(), pageSize(task));
                    store(task, page.issues(), page.nextCursor(), Issue::gitHubUpdatedAt, this::store);
                }
            }
        } catch (GitHubRateLimitedException e) {
            syncStore.postpone(task, e.retryAfter());
            log.warn("{} import of {} paused by the rate limit until {}", task.kind(), task.repository(), e.retryAfter());
        } catch (RuntimeException e) {
            int failures = task.failures() + 1;
            Instant nextRunAt = now().plus(properties.backoff().delayAfter(failures));
            String message = e.getClass().getSimpleName() + ": " + e.getMessage();
            syncStore.fail(task, nextRunAt, failures % FAILURES_BEFORE_RESTART == 0, message);
            log.warn("{} import of {} failed (attempt {}), retrying at {}: {}",
                    task.kind(), task.repository(), failures, nextRunAt, message);
        }
    }

    private <E> void store(Task task, List<E> entries, String nextCursor, Function<E, Instant> updatedAt,
            Consumer<E> save) {
        transactionTemplate.executeWithoutResult(status -> storePage(task, entries, nextCursor, updatedAt, save));
    }

    private <E> void storePage(Task task, List<E> entries, String nextCursor, Function<E, Instant> updatedAt,
            Consumer<E> save) {
        List<E> inRange = entries.stream()
                .filter(entry -> !updatedAt.apply(entry).isBefore(task.since()))
                .toList();
        // Entries come most recently updated first: one out of range means the rest are too.
        boolean last = nextCursor == null || inRange.size() < entries.size();

        // Progress first: if the claim is no longer ours, nothing else may be written.
        Instant now = now();
        boolean stillOurs = last
                ? syncStore.complete(task, now, task.passStartedAt().minus(properties.resyncOverlap()),
                        now.plus(properties.resyncInterval()))
                : syncStore.advance(task, nextCursor, now);
        if (!stillOurs) {
            log.info("Discarded a page of {} of {}: the import was restarted or taken over", task.kind(), task.repository());
            return;
        }
        inRange.forEach(save);
        log.debug("Stored {} entries of {} of {}", inRange.size(), task.kind(), task.repository());
        if (last) {
            log.info("{} history of {} is up to date", task.kind(), task.repository());
        }
    }

    private void store(Entry entry) {
        catalog.savePullRequestIfNewer(entry.pullRequest());
        if (entry.readyForReviewAt() != null) {
            catalog.recordReadyForReview(entry.pullRequest().id(), entry.readyForReviewAt());
        }
        entry.reviews().forEach(catalog::saveReview);
    }

    private void store(Issue issue) {
        catalog.saveIssueIfNewer(issue);
        if (issue.firstResponseAt() != null) {
            // Also when the stored issue is newer: a webhook may have saved it without its past comments.
            catalog.recordIssueResponse(issue.id(), issue.firstResponseAt());
        }
    }

    /** Halves the page on each failure: GitHub times out on pages that are too expensive. */
    private int pageSize(Task task) {
        int reduced = properties.pageSize() >> Math.min(task.failures(), 10);
        return Math.max(reduced, Math.min(MIN_PAGE_SIZE, properties.pageSize()));
    }

    /** In microseconds, the precision of PostgreSQL: the lease is compared for equality. */
    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }
}
