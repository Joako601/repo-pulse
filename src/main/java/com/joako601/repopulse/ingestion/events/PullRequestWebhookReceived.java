package com.joako601.repopulse.ingestion.events;

import com.joako601.repopulse.shared.RepositoryRef;

/**
 * A {@code pull_request} webhook was accepted. Published for every action (opened, edited,
 * synchronize, closed, labeled, ...); consumers filter the actions they care about.
 */
public record PullRequestWebhookReceived(
        String deliveryId,
        String action,
        long installationId,
        RepositoryInfo repository,
        PullRequestInfo pullRequest) {

    public RepositoryRef repositoryRef() {
        return repository.ref(installationId);
    }

    public boolean hasAction(String... candidates) {
        for (String candidate : candidates) {
            if (candidate.equals(action)) {
                return true;
            }
        }
        return false;
    }
}
