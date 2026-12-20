package com.joako601.repopulse.github.application;

import com.joako601.repopulse.ingestion.events.InstallationWebhookReceived;
import java.util.HashSet;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Use case: stop following repositories the App can no longer access.
 *
 * <p>Webhooks are not enough to know. When an installation goes from all repositories to selected ones,
 * GitHub reports only the selected ones as added and an empty list of removed ones. So after any change,
 * and once a day in case a webhook was lost, the current list is requested.
 */
@Service
public class RepositoryAccessService {

    private static final Logger log = LoggerFactory.getLogger(RepositoryAccessService.class);

    private final InstallationRepositories repositories;
    private final CatalogStore catalog;
    private final HistorySyncStore historySync;
    private final TransactionTemplate transactionTemplate;

    public RepositoryAccessService(InstallationRepositories repositories, CatalogStore catalog,
            HistorySyncStore historySync, TransactionTemplate transactionTemplate) {
        this.repositories = repositories;
        this.catalog = catalog;
        this.historySync = historySync;
        this.transactionTemplate = transactionTemplate;
    }

    /** Without a transaction, so that no database connection is held while calling GitHub. */
    @ApplicationModuleListener(propagation = Propagation.NOT_SUPPORTED)
    void on(InstallationWebhookReceived event) {
        switch (event.action()) {
            case "added", "removed", "unsuspend" -> removeInaccessible(event.installationId());
            default -> {
                // "created" lists every repository, and "deleted" or "suspend" leave no access to ask with
            }
        }
    }

    /** One installation failing does not stop the others; it is checked again the next time. */
    public void removeInaccessible() {
        for (long installationId : catalog.findActiveInstallations()) {
            try {
                removeInaccessible(installationId);
            } catch (RuntimeException e) {
                log.warn("Could not check the repositories of installation {}: {}", installationId, e.getMessage());
            }
        }
    }

    private void removeInaccessible(long installationId) {
        // Read before asking GitHub: one added in the meantime is not taken for inaccessible.
        Set<Long> inaccessible = new HashSet<>(catalog.findActiveRepositories(installationId));
        inaccessible.removeAll(repositories.accessibleTo(installationId));
        if (inaccessible.isEmpty()) {
            return;
        }
        transactionTemplate.executeWithoutResult(status -> {
            catalog.deactivateRepositories(inaccessible);
            historySync.reset(inaccessible);
        });
        log.info("Installation {} lost access to {} repositories", installationId, inaccessible.size());
    }
}
