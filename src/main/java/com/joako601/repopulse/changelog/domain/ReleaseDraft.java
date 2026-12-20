package com.joako601.repopulse.changelog.domain;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Content of a draft release. The generated notes sit between two marks, invisible on GitHub, and only
 * what is between them is ever rewritten: people can add text around them. The first mark also records
 * the proposed version, which tells a version chosen by a person from an outdated proposal.
 */
public record ReleaseDraft(String tagName, String name, String body) {

    private static final String START = "<!-- generated-changelog:start %s -->";
    private static final String END = "<!-- generated-changelog:end -->";
    private static final Pattern GENERATED = Pattern.compile(
            "<!-- generated-changelog:start (?<version>\\S+) -->.*?" + Pattern.quote(END), Pattern.DOTALL);

    public static ReleaseDraft create(SemanticVersion version, String notes) {
        return new ReleaseDraft(version.toString(), version.toString(), generated(version, notes));
    }

    public static boolean hasGeneratedNotes(String body) {
        return body != null && GENERATED.matcher(body).find();
    }

    /**
     * This draft with new notes and version, keeping what people changed.
     *
     * @return empty if someone removed the marks: the draft is theirs from then on
     */
    public Optional<ReleaseDraft> update(SemanticVersion version, String notes) {
        Matcher matcher = GENERATED.matcher(body == null ? "" : body);
        if (!matcher.find()) {
            return Optional.empty();
        }
        String proposed = matcher.group("version");
        String newBody = body.substring(0, matcher.start()) + generated(version, notes) + body.substring(matcher.end());
        return Optional.of(new ReleaseDraft(
                proposed.equals(tagName) ? version.toString() : tagName,
                proposed.equals(name) ? version.toString() : name,
                newBody));
    }

    private static String generated(SemanticVersion version, String notes) {
        return START.formatted(version) + "\n" + notes + "\n" + END;
    }
}
