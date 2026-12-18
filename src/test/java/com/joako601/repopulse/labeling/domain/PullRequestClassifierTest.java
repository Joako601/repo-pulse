package com.joako601.repopulse.labeling.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PullRequestClassifierTest {

    @Test
    void labelsTypeAndSize() {
        assertThat(PullRequestClassifier.desiredLabels("feat(api): add endpoint", "", 20, 5))
                .extracting(LabelDefinition::name)
                .containsExactly("type/feat", "size/S");
    }

    @Test
    void nonConventionalTitleStillGetsSizeLabel() {
        assertThat(PullRequestClassifier.desiredLabels("Update stuff", null, 1, 1))
                .extracting(LabelDefinition::name)
                .containsExactly("size/XS");
    }

    @Test
    void bangInTitleMarksBreakingChange() {
        assertThat(PullRequestClassifier.desiredLabels("feat!: drop Java 17", "", 300, 100))
                .extracting(LabelDefinition::name)
                .containsExactly("type/feat", "size/L", "breaking-change");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Some text.\n\nBREAKING CHANGE: config keys renamed",
            "BREAKING-CHANGE: the synonym also counts",
            "Inline mention of BREAKING CHANGE counts too"
    })
    void breakingChangeInBodyMarksBreakingChange(String body) {
        assertThat(PullRequestClassifier.desiredLabels("refactor: rename keys", body, 1, 1))
                .extracting(LabelDefinition::name)
                .contains("breaking-change");
    }

    @Test
    void breakingChangeKeywordIsCaseSensitive() {
        assertThat(PullRequestClassifier.desiredLabels("fix: x", "breaking change in lowercase", 1, 1))
                .extracting(LabelDefinition::name)
                .doesNotContain("breaking-change");
    }

    @Test
    void breakingChangeInBodyAppliesEvenWithoutConventionalTitle() {
        assertThat(PullRequestClassifier.desiredLabels("Big rewrite", "BREAKING CHANGE: everything", 1, 1))
                .extracting(LabelDefinition::name)
                .containsExactly("size/XS", "breaking-change");
    }
}
