package com.joako601.repopulse.changelog.domain;

import java.util.Comparator;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A stable version (semver.org) as written in a tag.
 *
 * @param prefix {@code "v"} or empty; kept, so a project's tags stay consistent
 */
public record SemanticVersion(String prefix, int major, int minor, int patch) implements Comparable<SemanticVersion> {

    /** Version proposed when the repository has none. */
    public static final SemanticVersion FIRST = new SemanticVersion("v", 0, 1, 0);

    // Up to 9 digits, which always fit in an int.
    private static final Pattern TAG =
            Pattern.compile("(v?)(0|[1-9]\\d{0,8})\\.(0|[1-9]\\d{0,8})\\.(0|[1-9]\\d{0,8})");
    private static final Comparator<SemanticVersion> ORDER = Comparator.comparingInt(SemanticVersion::major)
            .thenComparingInt(SemanticVersion::minor)
            .thenComparingInt(SemanticVersion::patch);

    /** Empty for prereleases and for tags that are not versions. */
    public static Optional<SemanticVersion> parse(String tag) {
        Matcher matcher = TAG.matcher(tag);
        if (!matcher.matches()) {
            return Optional.empty();
        }
        return Optional.of(new SemanticVersion(matcher.group(1), Integer.parseInt(matcher.group(2)),
                Integer.parseInt(matcher.group(3)), Integer.parseInt(matcher.group(4))));
    }

    /**
     * Version after these changes: major for a breaking change, minor for a feature, patch for anything
     * else. Before 1.0.0 nothing is considered stable, so a breaking change only raises the minor.
     */
    public SemanticVersion next(boolean breaking, boolean feature) {
        if (breaking && major > 0) {
            return new SemanticVersion(prefix, major + 1, 0, 0);
        }
        if (breaking || feature) {
            return new SemanticVersion(prefix, major, minor + 1, 0);
        }
        return new SemanticVersion(prefix, major, minor, patch + 1);
    }

    @Override
    public int compareTo(SemanticVersion other) {
        return ORDER.compare(this, other);
    }

    /** As written in the tag. */
    @Override
    public String toString() {
        return prefix + major + "." + minor + "." + patch;
    }
}
