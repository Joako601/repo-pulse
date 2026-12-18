package com.joako601.repopulse.labeling.domain;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * The full set of labels this service owns. Only these are ever added or removed; any other label
 * on a pull request belongs to people and is left alone.
 */
public final class ManagedLabels {

    public static final LabelDefinition BREAKING_CHANGE =
            new LabelDefinition("breaking-change", "e11d21", "Introduces a breaking change");

    private static final List<LabelDefinition> ALL = Stream.of(
                    Arrays.stream(CommitType.values()).map(CommitType::label),
                    Arrays.stream(SizeLabel.values()).map(SizeLabel::label),
                    Stream.of(BREAKING_CHANGE))
            .flatMap(s -> s)
            .toList();

    private ManagedLabels() {
    }

    public static List<LabelDefinition> all() {
        return ALL;
    }

    public static boolean isManaged(String labelName) {
        String key = labelName.toLowerCase(Locale.ROOT);
        return ALL.stream().anyMatch(label -> label.key().equals(key));
    }
}
