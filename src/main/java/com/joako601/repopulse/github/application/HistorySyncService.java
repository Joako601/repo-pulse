package com.joako601.repopulse.github.application;

import com.joako601.repopulse.github.GitHubRateLimitedException;
import com.joako601.repopulse.github.application.HistorySyncStore.Task;
import com.joako601.repopulse.github.application.PullRequestHistory.Entry;
import com.joako601.repopulse.github.application.PullRequestHistory.Page;
import com.joako601.repopulse.github.config.HistorySyncProperties;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Use case: import the pull request history of every repository, one page at a time, and read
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
    private final PullRequestHistory history;
    private final TransactionTemplate transactionTemplate;
    private final HistorySyncProperties properties;
    private final Clock clock;

    public HistorySyncService(HistorySyncStore syncStore, CatalogStore catalog, PullRequestHistory history,
            TransactionTemplate transactionTemplate, HistorySyncProperties properties, Clock clock) {
        this.syncStore = syncStore;
        this.catalog = catalog;
        this.history = history;
        this.transactionTemplate = transactionTemplate;
        this.properties = properties;
        this.clock = clock;
    }

    public void enqueueNewRepositories() {
        Instant now = now();
        int added = syncStore.enqueueNewRepositories(now, now.minus(properties.window()));
        if (added > 0) {
            log.info("Scheduled the history import of {} repositories", added);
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
            Page page = history.fetch(task.repository(), task.repositoryId(), task.cursor(), pageSize(task));
            transactionTemplate.executeWithoutResult(status -> store(task, page));
        } catch (GitHubRateLimitedException e) {
            syncStore.postpone(task, e.retryAfter());
            log.warn("History import of {} paused by the rate limit until {}", task.repository(), e.retryAfter());
        } catch (RuntimeException e) {
            int failures = task.failures() + 1;
            Instant nextRunAt = now().plus(properties.backoff().delayAfter(failures));
            String message = e.getClass().getSimpleName() + ": " + e.getMessage();
            syncStore.fail(task, nextRunAt, failures % FAILURES_BEFORE_RESTART == 0, message);
            log.warn("History import of {} failed (attempt {}), retrying at {}: {}",
                    task.repository(), failures, nextRunAt, message);
        }
    }

    private void store(Task task, Page page) {
        List<Entry> inRange = page.entries().stream()
                .filter(entry -> !entry.pullRequest().gitHubUpdatedAt().isBefore(task.since()))
                .toList();
        // Entries come most recently updated first: one out of range means the rest are too.
        boolean last = page.nextCursor() == null || inRange.size() < page.entries().size();

        // Progress first: if the claim is no longer ours, nothing else may be written.
        Instant now = now();
        boolean stillOurs = last
                ? syncStore.complete(task, now, task.passStartedAt().minus(properties.resyncOverlap()),
                        now.plus(properties.resyncInterval()))
                : syncStore.advance(task, page.nextCursor(), now);
        if (!stillOurs) {
            log.info("Discarded a history page of {}: the import was restarted or taken over", task.repository());
            return;
        }
        inRange.forEach(this::store);
        log.debug("Stored {} pull requests of {}", inRange.size(), task.repository());
        if (last) {
            log.info("History of {} is up to date", task.repository());
        }
    }

    private void store(Entry entry) {
        catalog.savePullRequestIfNewer(entry.pullRequest());
        if (entry.readyForReviewAt() != null) {
            catalog.recordReadyForReview(entry.pullRequest().id(), entry.readyForReviewAt());
        }
        entry.reviews().forEach(catalog::saveReview);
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
