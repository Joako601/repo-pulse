package com.joako601.repopulse.github.domain;

import java.util.Locale;
import java.util.Optional;

/**
 * Outcome of a submitted review. Pending reviews are drafts only their author sees, so they are not
 * represented.
 */
public enum ReviewState {
    APPROVED,
    CHANGES_REQUESTED,
    COMMENTED,
    DISMISSED;

    /** Parses GitHub's value, in any case; empty for pending or unknown states. */
    public static Optional<ReviewState> of(String gitHubState) {
        for (ReviewState state : values()) {
            if (state.name().equals(gitHubState.toUpperCase(Locale.ROOT))) {
                return Optional.of(state);
            }
        }
        return Optional.empty();
    }
}
