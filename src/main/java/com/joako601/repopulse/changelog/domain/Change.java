package com.joako601.repopulse.changelog.domain;

import com.joako601.repopulse.shared.CommitType;
import com.joako601.repopulse.shared.ConventionalTitle;

/**
 * A merged pull request as an entry of the changelog.
 *
 * @param type        null if the title does not follow Conventional Commits
 * @param scope       null if the title has none
 * @param description the title without type and scope
 */
public record Change(int number, CommitType type, String scope, String description, boolean breaking) {

    public static Change of(int number, String title, boolean breaking) {
        return ConventionalTitle.parse(title)
                .map(parsed -> new Change(number, parsed.type(), parsed.scope(), parsed.description(), breaking))
                .orElseGet(() -> new Change(number, null, null, title.strip(), breaking));
    }

    public Section section() {
        if (breaking) {
            return Section.BREAKING_CHANGES;
        }
        return switch (type) {
            case FEAT -> Section.FEATURES;
            case FIX -> Section.BUG_FIXES;
            case PERF -> Section.PERFORMANCE;
            case null, default -> Section.OTHER_CHANGES;
        };
    }
}
