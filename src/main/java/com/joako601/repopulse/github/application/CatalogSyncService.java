package com.joako601.repopulse.github.application;

import com.joako601.repopulse.github.domain.Installation;
import com.joako601.repopulse.github.domain.PullRequest;
import com.joako601.repopulse.github.domain.PullRequestState;
import com.joako601.repopulse.github.domain.Repository;
import com.joako601.repopulse.ingestion.events.InstallationWebhookReceived;
import com.joako601.repopulse.ingestion.events.InstallationWebhookReceived.RepositorySummary;
import com.joako601.repopulse.ingestion.events.PullRequestInfo;
import com.joako601.repopulse.ingestion.events.PullRequestWebhookReceived;
import com.joako601.repopulse.ingestion.events.RepositoryInfo;
import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Service;

/**
 * Keeps the local catalog in step with webhooks. Runs asynchronously in its own transaction after
 * the inbox worker commits; if it fails, the event publication stays incomplete and is retried.
 */
@Service
public class CatalogSyncService {

    private static final Logger log = LoggerFactory.getLogger(CatalogSyncService.class);

    private final CatalogStore store;
    private final Clock clock;

    public CatalogSyncService(CatalogStore store, Clock clock) {
        this.store = store;
        this.clock = clock;
    }

    @ApplicationModuleListener
    void on(PullRequestWebhookReceived event) {
        store.saveInstallation(Installation.idOnly(event.installationId()));
        store.saveRepository(toRepository(event.installationId(), event.repository()));
        boolean written = store.savePullRequestIfNewer(toPullRequest(event.repository().id(), event.pullRequest()));
        if (!written) {
            log.debug("Skipped stale pull request event {} for {}#{}", event.deliveryId(),
                    event.repository().fullName(), event.pullRequest().number());
        }
    }

    @ApplicationModuleListener
    void on(InstallationWebhookReceived event) {
        long installationId = event.installationId();
        var account = event.account();
        store.saveInstallation(account == null
                ? Installation.idOnly(installationId)
                : new Installation(installationId, account.id(), account.login(), account.type()));

        switch (event.action()) {
            case "deleted" -> store.markInstallationDeleted(installationId, clock.instant());
            case "suspend" -> store.markInstallationSuspended(installationId, clock.instant());
            case "unsuspend", "created", "new_permissions_accepted" -> store.markInstallationActive(installationId);
            default -> {
                // "added" / "removed" (installation_repositories): handled through the lists below
            }
        }
        if (!"deleted".equals(event.action())) {
            for (RepositorySummary repo : event.repositoriesAdded()) {
                store.saveRepository(new Repository(repo.id(), installationId, repo.owner(), repo.name(),
                        repo.isPrivate(), null));
            }
        }
        store.deactivateRepositories(event.repositoriesRemoved().stream().map(RepositorySummary::id).toList());
        log.info("Installation {} {}: +{} / -{} repositories", installationId, event.action(),
                event.repositoriesAdded().size(), event.repositoriesRemoved().size());
    }

    private static Repository toRepository(long installationId, RepositoryInfo repo) {
        return new Repository(repo.id(), installationId, repo.owner(), repo.name(), repo.isPrivate(), repo.defaultBranch());
    }

    private static PullRequest toPullRequest(long repositoryId, PullRequestInfo pr) {
        return new PullRequest(pr.id(), repositoryId, pr.number(), pr.title(), pr.authorLogin(),
                PullRequestState.of(pr.state(), pr.merged()), pr.draft(),
                pr.additions(), pr.deletions(), pr.changedFiles(), pr.headSha(), pr.baseRef(),
                pr.createdAt(), pr.mergedAt(), pr.closedAt(), pr.updatedAt());
    }
}
