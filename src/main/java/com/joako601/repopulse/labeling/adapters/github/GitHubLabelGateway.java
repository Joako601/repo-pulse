package com.joako601.repopulse.labeling.adapters.github;

import com.joako601.repopulse.github.GitHubApi;
import com.joako601.repopulse.github.LabelInfo;
import com.joako601.repopulse.github.PullRequestSnapshot;
import com.joako601.repopulse.labeling.application.LabelGateway;
import com.joako601.repopulse.labeling.domain.LabelDefinition;
import com.joako601.repopulse.shared.RepositoryRef;
import java.util.Collection;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * Implements the labeling port with the github module's public {@link GitHubApi}. Translating
 * types here keeps the labeling domain unaware of GitHub's API shapes.
 */
@Component
class GitHubLabelGateway implements LabelGateway {

    private final GitHubApi gitHub;

    GitHubLabelGateway(GitHubApi gitHub) {
        this.gitHub = gitHub;
    }

    @Override
    public PullRequestContent fetchPullRequest(RepositoryRef repository, int number) {
        PullRequestSnapshot pr = gitHub.getPullRequest(repository, number);
        return new PullRequestContent(pr.title(), pr.body(), pr.additions(), pr.deletions(), pr.labels());
    }

    @Override
    public Set<String> repositoryLabelKeys(RepositoryRef repository) {
        return gitHub.listRepositoryLabels(repository).stream()
                .map(label -> label.name().toLowerCase(Locale.ROOT))
                .collect(Collectors.toSet());
    }

    @Override
    public void createLabel(RepositoryRef repository, LabelDefinition label) {
        gitHub.createLabel(repository, new LabelInfo(label.name(), label.color(), label.description()));
    }

    @Override
    public void addLabels(RepositoryRef repository, int number, Collection<String> labels) {
        gitHub.addLabels(repository, number, labels);
    }

    @Override
    public void removeLabel(RepositoryRef repository, int number, String label) {
        gitHub.removeLabel(repository, number, label);
    }
}
