package com.joako601.repopulse.github.adapters.scheduling;

import com.joako601.repopulse.github.application.HistorySyncService;
import com.joako601.repopulse.github.config.HistorySyncProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Drives the history import. Pages are fetched one after another, never in parallel, as GitHub asks
 * to avoid its secondary rate limits.
 */
@Component
@ConditionalOnBooleanProperty(name = "app.history.enabled", matchIfMissing = true)
class HistorySyncJob {

    private static final Logger log = LoggerFactory.getLogger(HistorySyncJob.class);

    private final HistorySyncService historySync;
    private final int pagesPerRound;

    HistorySyncJob(HistorySyncService historySync, HistorySyncProperties properties) {
        this.historySync = historySync;
        this.pagesPerRound = properties.pagesPerRound();
    }

    @Scheduled(fixedDelayString = "${app.history.poll-interval:5s}")
    void run() {
        try {
            historySync.enqueueNewRepositories();
            for (int i = 0; i < pagesPerRound && historySync.syncNextPage(); i++) {
                // keep importing while pages are due
            }
        } catch (RuntimeException e) {
            log.error("History import round failed; will retry on the next round", e);
        }
    }
}
