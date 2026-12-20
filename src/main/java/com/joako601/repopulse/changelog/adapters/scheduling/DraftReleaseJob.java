package com.joako601.repopulse.changelog.adapters.scheduling;

import com.joako601.repopulse.changelog.application.DraftReleaseService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Updates the draft releases that are due, one after another.
 */
@Component
@ConditionalOnBooleanProperty(name = "app.releases.enabled", matchIfMissing = true)
class DraftReleaseJob {

    private static final Logger log = LoggerFactory.getLogger(DraftReleaseJob.class);
    private static final int MAX_PER_ROUND = 20;

    private final DraftReleaseService draftReleases;

    DraftReleaseJob(DraftReleaseService draftReleases) {
        this.draftReleases = draftReleases;
    }

    @Scheduled(fixedDelayString = "${app.releases.poll-interval:5s}")
    void run() {
        try {
            for (int i = 0; i < MAX_PER_ROUND && draftReleases.updateNext(); i++) {
                // keep updating while drafts are due
            }
        } catch (RuntimeException e) {
            log.error("Draft release round failed; will retry on the next round", e);
        }
    }
}
