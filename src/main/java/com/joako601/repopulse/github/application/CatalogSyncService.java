package com.joako601.repopulse.github.application;

import com.joako601.repopulse.github.PullRequestMerged;
import com.joako601.repopulse.github.domain.Installation;
import com.joako601.repopulse.github.domain.PullRequest;
import com.joako601.repopulse.github.domain.PullRequestReview;
import com.joako601.repopulse.github.domain.PullRequestState;
import com.joako601.repopulse.github.domain.Repository;
import com.joako601.repopulse.github.domain.ReviewState;
import com.joako601.repopulse.ingestion.events.InstallationWebhookReceived;
import com.joako601.repopulse.ingestion.events.InstallationWebhookReceived.RepositorySummary;
import com.joako601.repopulse.ingestion.events.PullRequestInfo;
import com.joako601.repopulse.ingestion.events.PullRequestReviewWebhookReceived;
import com.joako601.repopulse.ingestion.events.PullRequestWebhookReceived;
import com.joako601.repopulse.ingestion.events.RepositoryInfo;
import com.joako601.repopulse.shared.RepositoryRef;
import java.time.Clock;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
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
    private final HistorySyncStore historySync;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public CatalogSyncService(CatalogStore store, HistorySyncStore historySync, ApplicationEventPublisher events,
            Clock clock) {
        this.store = store;
        this.historySync = historySync;
        this.events = events;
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
        if (event.hasAction("ready_for_review")) {
            store.recordReadyForReview(event.pullRequest().id(), event.pullRequest().updatedAt());
        }
        if (event.pullRequest().merged() && (event.hasAction("closed") || event.hasAction("edited"))) {
            events.publishEvent(merged(event));
        }
    }

    private static PullRequestMerged merged(PullRequestWebhookReceived event) {
        RepositoryInfo repo = event.repository();
        return new PullRequestMerged(repo.id(), new RepositoryRef(event.installationId(), repo.owner(), repo.name()),
                event.pullRequest().number(), Objects.equals(event.pullRequest().baseRef(), repo.defaultBranch()));
    }

    @ApplicationModuleListener
    void on(PullRequestReviewWebhookReceived event) {
        var review = event.review();
        Optional<ReviewState> state = ReviewState.of(review.state());
        if (state.isEmpty()) {
            log.warn("Ignored review {} with unknown state", event.deliveryId());
            return;
        }
        store.saveInstallation(Installation.idOnly(event.installationId()));
        store.saveRepository(toRepository(event.installationId(), event.repository()));
        store.savePullRequestIfNewer(toPullRequest(event.repository().id(), event.pullRequest()));
        store.saveReview(new PullRequestReview(review.id(), event.pullRequest().id(), review.reviewerLogin(),
                review.reviewerIsBot(), state.get(), review.submittedAt()));
    }

    @ApplicationModuleListener
    void on(InstallationWebhookReceived event) {
        long installationId = event.installationId();
        var account = event.account();
        store.saveInstallation(account == null
                ? Installation.idOnly(installationId)
                : new Installation(installationId, account.id(), account.login(), account.type()));

        switch (event.action()) {
            case "deleted" -> {
                store.markInstallationDeleted(installationId, clock.instant());
                historySync.resetInstallation(installationId);
            }
            case "suspend" -> store.markInstallationSuspended(installationId, clock.instant());
            case "unsuspend" -> {
                store.markInstallationActive(installationId);
                // No webhooks arrived while suspended: import again what was missed.
                historySync.resetInstallation(installationId);
            }
            case "created", "new_permissions_accepted" -> store.markInstallationActive(installationId);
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
        List<Long> removed = event.repositoriesRemoved().stream().map(RepositorySummary::id).toList();
        store.deactivateRepositories(removed);
        historySync.reset(removed);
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
                pr.createdAt(), pr.mergedAt(), pr.closedAt(), pr.updatedAt(), pr.mergeCommitSha(),
                pr.breakingChange());
    }
}
