package com.joako601.repopulse.github;

import com.joako601.repopulse.shared.RepositoryRef;
import java.util.Collection;
import java.util.List;

/**
 * Public port of the github module: the GitHub operations other modules may perform. Calls are made
 * as the App installation in {@link RepositoryRef#installationId()}; authentication, rate-limit
 * tracking and conditional requests (ETag) are handled behind this interface.
 *
 * <p>All methods throw {@link GitHubApiException} (or {@link GitHubRateLimitedException}) on failure.
 */
public interface GitHubApi {

    /** Current state of a pull request. Served from the ETag cache when unchanged. */
    PullRequestSnapshot getPullRequest(RepositoryRef repository, int number);

    /** All labels defined in the repository (follows pagination). */
    List<LabelInfo> listRepositoryLabels(RepositoryRef repository);

    /** Creates a label; succeeds silently if a label with that name already exists. */
    void createLabel(RepositoryRef repository, LabelInfo label);

    /** Adds labels to an issue or pull request, keeping the ones it already has. */
    void addLabels(RepositoryRef repository, int issueNumber, Collection<String> labels);

    /** Removes a label from an issue or pull request; succeeds silently if it was not there. */
    void removeLabel(RepositoryRef repository, int issueNumber, String label);
}
