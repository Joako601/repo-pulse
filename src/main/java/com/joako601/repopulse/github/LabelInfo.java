package com.joako601.repopulse.github;

import java.util.Objects;

/**
 * A repository label.
 *
 * @param color six hex digits without {@code #}, as GitHub expects
 */
public record LabelInfo(String name, String color, String description) {

    public LabelInfo {
        Objects.requireNonNull(name, "name");
    }
}
