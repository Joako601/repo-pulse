package com.joako601.repopulse.changelog.domain;

/**
 * Parts of a changelog, in the order they appear.
 */
public enum Section {
    BREAKING_CHANGES("Breaking changes"),
    FEATURES("Features"),
    BUG_FIXES("Bug fixes"),
    PERFORMANCE("Performance"),
    OTHER_CHANGES("Other changes");

    private final String title;

    Section(String title) {
        this.title = title;
    }

    public String title() {
        return title;
    }
}
