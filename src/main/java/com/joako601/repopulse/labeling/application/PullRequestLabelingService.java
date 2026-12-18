package com.joako601.repopulse.labeling.application;

import com.joako601.repopulse.ingestion.events.PullRequestWebhookReceived;
import com.joako601.repopulse.labeling.application.LabelGateway.PullRequestContent;
import com.joako601.repopulse.labeling.domain.LabelDefinition;
import com.joako601.repopulse.labeling.domain.LabelPlan;
import com.joako601.repopulse.labeling.domain.PullRequestClassifier;
import com.joako601.repopulse.shared.RepositoryRef;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.List;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;

/**
 * Use case: keep a pull request's type, size and breaking-change labels in line with its content.
 *
 * <p>The webhook only triggers the work; the pull request is re-read from GitHub (cheap thanks to
 * the ETag cache) so the result is correct even if events are handled out of order. Any GitHub
 * error propagates, leaving the event publication failed so it is retried with backoff.
 */
@Service
public class PullRequestLabelingService {

    private static final Logger log = LoggerFactory.getLogger(PullRequestLabelingService.class);
    private static final String[] TRIGGERING_ACTIONS = { "opened", "edited", "synchronize", "reopened" };

    private final LabelGateway gateway;
    private final MeterRegistry meterRegistry;

    public PullRequestLabelingService(LabelGateway gateway, MeterRegistry meterRegistry) {
        this.gateway = gateway;
        this.meterRegistry = meterRegistry;
    }

    /**
     * Runs without a transaction: this listener only talks to GitHub, and holding a pooled database
     * connection during slow HTTP calls could starve webhook ingestion.
     */
    @ApplicationModuleListener(propagation = Propagation.NOT_SUPPORTED)
    void on(PullRequestWebhookReceived event) {
        if (!event.hasAction(TRIGGERING_ACTIONS)) {
            return;
        }
        label(event.repositoryRef(), event.pullRequest().number());
    }

    public LabelPlan label(RepositoryRef repository, int number) {
        PullRequestContent pr = gateway.fetchPullRequest(repository, number);
        Set<LabelDefinition> desired =
                PullRequestClassifier.desiredLabels(pr.title(), pr.body(), pr.additions(), pr.deletions());
        LabelPlan plan = LabelPlan.reconcile(pr.labels(), desired);

        if (plan.isEmpty()) {
            log.debug("Labels of {}#{} already up to date", repository.fullName(), number);
            return plan;
        }

        ensureLabelsExist(repository, plan.toAdd());
        // Add before removing, so the pull request never goes without a size label.
        gateway.addLabels(repository, number, plan.toAdd().stream().map(LabelDefinition::name).toList());
        plan.toRemove().forEach(label -> gateway.removeLabel(repository, number, label));

        meterRegistry.counter("labeling.changes", "operation", "added").increment(plan.toAdd().size());
        meterRegistry.counter("labeling.changes", "operation", "removed").increment(plan.toRemove().size());
        log.info("Labeled {}#{}: +{} -{}", repository.fullName(), number,
                plan.toAdd().stream().map(LabelDefinition::name).toList(), plan.toRemove());
        return plan;
    }

    private void ensureLabelsExist(RepositoryRef repository, List<LabelDefinition> labels) {
        Set<String> existing = gateway.repositoryLabelKeys(repository);
        labels.stream()
                .filter(label -> !existing.contains(label.key()))
                .forEach(label -> gateway.createLabel(repository, label));
    }
}
