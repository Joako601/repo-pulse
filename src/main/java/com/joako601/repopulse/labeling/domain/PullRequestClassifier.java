package com.joako601.repopulse.labeling.domain;

import com.joako601.repopulse.shared.ConventionalTitle;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Decides which managed labels a pull request should carry, from its title, body and size.
 */
public final class PullRequestClassifier {

    private PullRequestClassifier() {
    }

    public static Set<LabelDefinition> desiredLabels(String title, String body, int additions, int deletions) {
        Set<LabelDefinition> labels = new LinkedHashSet<>();
        ConventionalTitle.parse(title).ifPresent(parsed -> labels.add(TypeLabel.of(parsed.type()).label()));
        labels.add(SizeLabel.of(additions, deletions).label());
        if (ConventionalTitle.announcesBreakingChange(title, body)) {
            labels.add(ManagedLabels.BREAKING_CHANGE);
        }
        return labels;
    }
}
