package com.joako601.repopulse.changelog.domain;

import java.util.regex.Pattern;

/**
 * Writes a changelog as Markdown.
 */
public final class ReleaseNotes {

    private static final Pattern MARKDOWN = Pattern.compile("[\\\\`*_\\[\\]<>&~]");
    /** GitHub accepts 125,000 characters; the rest is for what people add. */
    static final int MAX_LENGTH = 100_000;
    private static final String ZERO_WIDTH_SPACE = "\u200B";

    private ReleaseNotes() {
    }

    public static String markdown(Changelog changelog) {
        StringBuilder notes = new StringBuilder();
        changelog.sections().forEach((section, changes) -> {
            notes.append("## ").append(section.title()).append("\n\n");
            for (Change change : changes) {
                notes.append("- ");
                if (change.scope() != null) {
                    notes.append("**").append(literal(change.scope())).append(":** ");
                }
                notes.append(literal(change.description())).append(" (#").append(change.number()).append(")\n");
            }
            notes.append('\n');
        });
        Integer unlinked = changelog.unlinkedCommits();
        if (unlinked != null && unlinked > 0) {
            notes.append("_").append(unlinked)
                    .append(unlinked == 1 ? " commit is" : " commits are")
                    .append(" not linked to a pull request._\n");
        }
        return limit(notes.toString().strip());
    }

    private static String limit(String notes) {
        if (notes.length() <= MAX_LENGTH) {
            return notes;
        }
        return notes.substring(0, notes.lastIndexOf('\n', MAX_LENGTH)).strip()
                + "\n\n_This list was cut because it is too long._";
    }

    /**
     * Titles are written by anyone who opens a pull request, so they are shown exactly as typed: no
     * formatting, links, images or HTML. A mention would notify people when the release is published;
     * the invisible space after {@code @} prevents it.
     */
    private static String literal(String text) {
        return MARKDOWN.matcher(text).replaceAll("\\\\$0").replace("@", "@" + ZERO_WIDTH_SPACE);
    }
}
