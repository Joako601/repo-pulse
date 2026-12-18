package com.joako601.repopulse.labeling.domain;

import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The changes needed to move a pull request from its current labels to the desired managed labels.
 * Reconciliation is idempotent: applying a plan and computing it again yields an empty plan.
 *
 * @param toAdd    desired labels the pull request does not have yet
 * @param toRemove managed labels it has but should not (e.g. the previous {@code size/*})
 */
public record LabelPlan(List<LabelDefinition> toAdd, List<String> toRemove) {

    public LabelPlan {
        toAdd = List.copyOf(toAdd);
        toRemove = List.copyOf(toRemove);
    }

    public static LabelPlan reconcile(Collection<String> currentLabels, Collection<LabelDefinition> desired) {
        Set<String> currentKeys = currentLabels.stream()
                .map(name -> name.toLowerCase(Locale.ROOT))
                .collect(Collectors.toSet());
        Set<String> desiredKeys = desired.stream().map(LabelDefinition::key).collect(Collectors.toSet());

        List<LabelDefinition> toAdd = desired.stream()
                .filter(label -> !currentKeys.contains(label.key()))
                .toList();
        List<String> toRemove = currentLabels.stream()
                .filter(ManagedLabels::isManaged)
                .filter(name -> !desiredKeys.contains(name.toLowerCase(Locale.ROOT)))
                .toList();
        return new LabelPlan(toAdd, toRemove);
    }

    public boolean isEmpty() {
        return toAdd.isEmpty() && toRemove.isEmpty();
    }
}
