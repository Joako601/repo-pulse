package com.joako601.repopulse.shared;

import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A pull request title in Conventional Commits form: {@code type(scope)!: description}.
 *
 * <p>Parsing follows the specification (conventionalcommits.org v1.0.0): the type is a known keyword
 * (case-insensitive), the scope is an optional non-empty noun in parentheses, {@code !} marks a
 * breaking change, and a colon plus at least one space precede a non-empty description.
 *
 * <p>GitHub's own revert button produces {@code Revert "original title"}, which is not
 * conventional; it is recognized as {@link CommitType#REVERT} because the intent is unambiguous.
 */
public record ConventionalTitle(CommitType type, String scope, boolean breaking, String description) {

    private static final Pattern CONVENTIONAL = Pattern.compile(
            "^(?<type>[A-Za-z]+)(?:\\((?<scope>[^()\\r\\n]+)\\))?(?<bang>!)?:\\s+(?<description>\\S.*)$");
    private static final Pattern GITHUB_REVERT = Pattern.compile("^Revert \"(?<original>.+)\"$");

    public ConventionalTitle {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(description, "description");
    }

    /**
     * Whether a pull request announces a breaking change: {@code !} in its title, or a
     * {@code BREAKING CHANGE} / {@code BREAKING-CHANGE} footer in its body. The specification treats
     * both spellings as synonyms and requires uppercase, so the check is case-sensitive.
     */
    public static boolean announcesBreakingChange(String title, String body) {
        return parse(title).map(ConventionalTitle::breaking).orElse(false)
                || body != null && (body.contains("BREAKING CHANGE") || body.contains("BREAKING-CHANGE"));
    }

    /**
     * @return the parsed title, or empty if it does not follow Conventional Commits or uses an
     *         unknown type
     */
    public static Optional<ConventionalTitle> parse(String title) {
        if (title == null) {
            return Optional.empty();
        }
        String trimmed = title.strip();

        Matcher revert = GITHUB_REVERT.matcher(trimmed);
        if (revert.matches()) {
            return Optional.of(new ConventionalTitle(CommitType.REVERT, null, false, revert.group("original")));
        }

        Matcher matcher = CONVENTIONAL.matcher(trimmed);
        if (!matcher.matches()) {
            return Optional.empty();
        }
        return CommitType.fromKeyword(matcher.group("type"))
                .map(type -> new ConventionalTitle(
                        type,
                        matcher.group("scope") == null ? null : matcher.group("scope").strip(),
                        matcher.group("bang") != null,
                        matcher.group("description").strip()));
    }
}
