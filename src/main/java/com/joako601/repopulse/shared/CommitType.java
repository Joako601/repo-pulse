package com.joako601.repopulse.shared;

import java.util.Arrays;
import java.util.Optional;

/**
 * Conventional Commits types recognized in pull request titles.
 */
public enum CommitType {
    FEAT,
    FIX,
    PERF,
    REFACTOR,
    DOCS,
    TEST,
    BUILD,
    CI,
    STYLE,
    CHORE,
    REVERT;

    /** Case-insensitive, as the Conventional Commits specification allows. */
    public static Optional<CommitType> fromKeyword(String keyword) {
        return Arrays.stream(values())
                .filter(type -> type.name().equalsIgnoreCase(keyword))
                .findFirst();
    }
}
