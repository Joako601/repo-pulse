package com.joako601.repopulse.labeling.domain;

import com.joako601.repopulse.shared.CommitType;
import java.util.Locale;

/**
 * The label of each {@link CommitType}.
 */
public enum TypeLabel {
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

    TypeLabel(String color, String description) {
        this.label = new LabelDefinition(LABEL_PREFIX + name().toLowerCase(Locale.ROOT), color, description);
    }

    public LabelDefinition label() {
        return label;
    }

    public static TypeLabel of(CommitType type) {
        return valueOf(type.name());
    }
}
