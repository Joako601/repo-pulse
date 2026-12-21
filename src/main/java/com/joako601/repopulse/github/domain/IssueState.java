package com.joako601.repopulse.github.domain;

import java.util.Locale;

public enum IssueState {
    OPEN,
    CLOSED;

    /** From GitHub's {@code open} or {@code closed}, in any case. */
    public static IssueState of(String state) {
        return valueOf(state.toUpperCase(Locale.ROOT));
    }
}
