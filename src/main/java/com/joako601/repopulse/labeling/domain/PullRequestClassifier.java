package com.joako601.repopulse.labeling.domain;

import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;

/**
 * Decides which managed labels a pull request should carry, from its title, body and size.
 */
public final class PullRequestClassifier {

    private PullRequestClassifier() {
    }

    public static Set<LabelDefinition> desiredLabels(String title, String body, int additions, int deletions) {
        Set<LabelDefinition> labels = new LinkedHashSet<>();
        Optional<ConventionalTitle> conventional = ConventionalTitle.parse(title);
        conventional.ifPresent(parsed -> labels.add(parsed.type().label()));
        labels.add(SizeLabel.of(additions, deletions).label());
        if (isBreaking(conventional, body)) {
            labels.add(ManagedLabels.BREAKING_CHANGE);
        }
        return labels;
    }

    /**
     * {@code !} in the title, or a {@code BREAKING CHANGE} / {@code BREAKING-CHANGE} footer in the
     * body. The specification treats both spellings as synonyms and requires uppercase, so the check
     * is case-sensitive.
     */
    static boolean isBreaking(Optional<ConventionalTitle> title, String body) {
        if (title.map(ConventionalTitle::breaking).orElse(false)) {
            return true;
        }
        return body != null && (body.contains("BREAKING CHANGE") || body.contains("BREAKING-CHANGE"));
    }
}
