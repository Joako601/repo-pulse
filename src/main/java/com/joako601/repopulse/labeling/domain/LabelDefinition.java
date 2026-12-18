package com.joako601.repopulse.labeling.domain;

import java.util.Locale;
import java.util.Objects;

/**
 * A label this service manages: its name plus the color and description used when creating it.
 *
 * @param color six hex digits without {@code #}
 */
public record LabelDefinition(String name, String color, String description) {

    public LabelDefinition {
        Objects.requireNonNull(name, "name");
        if (color == null || !color.matches("[0-9a-fA-F]{6}")) {
            throw new IllegalArgumentException("color must be six hex digits: " + color);
        }
    }

    /** GitHub label names are case-insensitive. */
    public String key() {
        return name.toLowerCase(Locale.ROOT);
    }
}
