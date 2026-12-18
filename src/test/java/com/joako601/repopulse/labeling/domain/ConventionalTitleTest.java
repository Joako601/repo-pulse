package com.joako601.repopulse.labeling.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class ConventionalTitleTest {

    @ParameterizedTest
    @EnumSource(CommitType.class)
    void recognizesEveryConfiguredType(CommitType type) {
        String title = type.name().toLowerCase() + ": do something";

        assertThat(ConventionalTitle.parse(title)).hasValueSatisfying(parsed -> {
            assertThat(parsed.type()).isEqualTo(type);
            assertThat(parsed.scope()).isNull();
            assertThat(parsed.breaking()).isFalse();
            assertThat(parsed.description()).isEqualTo("do something");
        });
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "feat(api): add endpoint        | FEAT     | api  | false | add endpoint",
            "fix(parser)!: drop v1 syntax   | FIX      | parser | true | drop v1 syntax",
            "refactor!: rename module       | REFACTOR |      | true  | rename module",
            "FEAT: shouting is allowed      | FEAT     |      | false | shouting is allowed",
            "Docs(readme): typo             | DOCS     | readme | false | typo",
            "chore:   extra spaces          | CHORE    |      | false | extra spaces",
            "  perf: leading whitespace     | PERF     |      | false | leading whitespace"
    })
    void parsesScopeBreakingMarkAndDescription(String title, CommitType type, String scope, boolean breaking,
            String description) {
        assertThat(ConventionalTitle.parse(title))
                .contains(new ConventionalTitle(type, scope, breaking, description));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            "Add new feature",                 // no type
            "feature: not a known type",       // unknown keyword
            "wip: work in progress",           // unknown keyword
            "feat:no space after colon",       // the space is required
            "feat: ",                          // empty description
            "feat(): empty scope",             // scope must not be empty
            "feat(api) : space before colon",
            "feat(a(b)): nested parens",
            "[feat] bracket style"
    })
    void rejectsNonConventionalTitles(String title) {
        assertThat(ConventionalTitle.parse(title)).isEmpty();
    }

    @Test
    void treatsGitHubRevertTitlesAsRevert() {
        assertThat(ConventionalTitle.parse("Revert \"feat(api): add endpoint\""))
                .hasValueSatisfying(parsed -> {
                    assertThat(parsed.type()).isEqualTo(CommitType.REVERT);
                    assertThat(parsed.description()).isEqualTo("feat(api): add endpoint");
                });
    }
}
