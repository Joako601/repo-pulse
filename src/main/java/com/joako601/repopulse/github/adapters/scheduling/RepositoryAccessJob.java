package com.joako601.repopulse.github.adapters.scheduling;

import com.joako601.repopulse.github.application.RepositoryAccessService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Checks repository access shortly after startup and then as often as the history is read again.
 */
@Component
@ConditionalOnBooleanProperty(name = "app.history.enabled", matchIfMissing = true)
class RepositoryAccessJob {

    private static final Logger log = LoggerFactory.getLogger(RepositoryAccessJob.class);

    private final RepositoryAccessService access;

    RepositoryAccessJob(RepositoryAccessService access) {
        this.access = access;
    }

    @Scheduled(initialDelayString = "5s", fixedDelayString = "${app.history.resync-interval:24h}")
    void run() {
        try {
            access.removeInaccessible();
        } catch (RuntimeException e) {
            log.error("Repository access check failed; will retry on the next round", e);
        }
    }
}
