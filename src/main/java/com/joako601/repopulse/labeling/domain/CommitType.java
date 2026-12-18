package com.joako601.repopulse.labeling.domain;

import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;

/**
 * Conventional Commits types recognized in pull request titles, each mapped to a {@code type/*}
 * label. The order is the order changelogs (phase 2) will group by.
 */
public enum CommitType {
    FEAT("a2eeef", "New feature"),
    FIX("d73a4a", "Bug fix"),
    PERF("fbca04", "Performance improvement"),
    REFACTOR("c5def5", "Code change that neither fixes a bug nor adds a feature"),
    DOCS("0075ca", "Documentation only"),
    TEST("bfd4f2", "Adds or corrects tests"),
    BUILD("006b75", "Build system or external dependencies"),
    CI("5319e7", "Continuous integration configuration"),
    STYLE("f9d0c4", "Formatting, no code meaning change"),
    CHORE("ededed", "Maintenance"),
    REVERT("b60205", "Reverts a previous change");

    public static final String LABEL_PREFIX = "type/";

    private final LabelDefinition label;

    CommitType(String color, String description) {
        this.label = new LabelDefinition(LABEL_PREFIX + name().toLowerCase(Locale.ROOT), color, description);
    }

    public LabelDefinition label() {
        return label;
    }

    /** Case-insensitive, as the Conventional Commits specification allows. */
    public static Optional<CommitType> fromKeyword(String keyword) {
        return Arrays.stream(values())
                .filter(type -> type.name().equalsIgnoreCase(keyword))
                .findFirst();
    }
}
