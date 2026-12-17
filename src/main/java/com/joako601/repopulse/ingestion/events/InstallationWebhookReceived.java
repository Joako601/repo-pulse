package com.joako601.repopulse.ingestion.events;

import java.util.List;

/**
 * An {@code installation} or {@code installation_repositories} webhook was accepted: the App was
 * installed, removed, suspended, or the set of repositories it can access changed.
 *
 * @param action GitHub's action: {@code created}, {@code deleted}, {@code suspend},
 *               {@code unsuspend}, {@code new_permissions_accepted}, {@code added}, {@code removed}
 */
public record InstallationWebhookReceived(
        String deliveryId,
        String action,
        long installationId,
        Account account,
        List<RepositorySummary> repositoriesAdded,
        List<RepositorySummary> repositoriesRemoved) {

    public InstallationWebhookReceived {
        repositoriesAdded = repositoriesAdded == null ? List.of() : List.copyOf(repositoriesAdded);
        repositoriesRemoved = repositoriesRemoved == null ? List.of() : List.copyOf(repositoriesRemoved);
    }

    /** The user or organization the App is installed on. */
    public record Account(long id, String login, String type) {
    }

    /** Repositories in installation payloads only carry these fields. */
    public record RepositorySummary(long id, String fullName, boolean isPrivate) {

        public String owner() {
            return fullName.substring(0, fullName.indexOf('/'));
        }

        public String name() {
            return fullName.substring(fullName.indexOf('/') + 1);
        }
    }
}
