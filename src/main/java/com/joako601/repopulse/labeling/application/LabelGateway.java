package com.joako601.repopulse.labeling.application;

import com.joako601.repopulse.labeling.domain.LabelDefinition;
import com.joako601.repopulse.shared.RepositoryRef;
import java.util.Collection;
import java.util.List;
import java.util.Set;

/**
 * Outbound port of the labeling module: reads pull requests and changes labels on the code host.
 */
public interface LabelGateway {

    /** Current title, body, size and labels of the pull request. */
    PullRequestContent fetchPullRequest(RepositoryRef repository, int number);

    /** Names of the labels defined in the repository, lower-cased. */
    Set<String> repositoryLabelKeys(RepositoryRef repository);

    void createLabel(RepositoryRef repository, LabelDefinition label);

    void addLabels(RepositoryRef repository, int number, Collection<String> labels);

    void removeLabel(RepositoryRef repository, int number, String label);

    record PullRequestContent(String title, String body, int additions, int deletions, List<String> labels) {

        public PullRequestContent {
            labels = labels == null ? List.of() : List.copyOf(labels);
        }
    }
}
