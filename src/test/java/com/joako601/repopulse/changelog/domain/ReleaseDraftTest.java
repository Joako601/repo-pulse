package com.joako601.repopulse.changelog.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.joako601.repopulse.changelog.domain.Changelog.MergedPullRequest;
import java.util.List;
import org.junit.jupiter.api.Test;

class ReleaseDraftTest {

    private static final SemanticVersion V1_1 = SemanticVersion.parse("v1.1.0").orElseThrow();
    private static final SemanticVersion V2 = SemanticVersion.parse("v2.0.0").orElseThrow();

    @Test
    void replacesVersionAndNotes() {
        var updated = ReleaseDraft.create(V1_1, "- old").update(V2, "- new");

        assertThat(updated).contains(ReleaseDraft.create(V2, "- new"));
    }

    @Test
    void keepsTextAddedAroundTheNotes() {
        var draft = ReleaseDraft.create(V1_1, "- old");
        // The web editor sends Windows line breaks.
        var edited = new ReleaseDraft("v1.1.0", "v1.1.0", "Thanks all!\r\n" + draft.body().replace("\n", "\r\n") + "\r\nBye");

        assertThat(edited.update(V2, "- new $1 \\")).hasValueSatisfying(updated ->
                assertThat(updated.body()).startsWith("Thanks all!\r\n").endsWith("\r\nBye")
                        .contains("- new $1 \\").doesNotContain("- old"));
    }

    @Test
    void keepsAVersionAndNameChosenByAPerson() {
        var draft = ReleaseDraft.create(V1_1, "- old");
        var edited = new ReleaseDraft("v3.0.0", "The big one", draft.body());

        var updated = edited.update(V2, "- new").orElseThrow();

        assertThat(updated.tagName()).isEqualTo("v3.0.0");
        assertThat(updated.name()).isEqualTo("The big one");
        // Also on later updates
        assertThat(updated.update(V2, "- newer").orElseThrow().tagName()).isEqualTo("v3.0.0");
    }

    @Test
    void leavesADraftWithoutMarksAlone() {
        assertThat(new ReleaseDraft("v1.1.0", "v1.1.0", "My own notes").update(V2, "- new")).isEmpty();
        assertThat(new ReleaseDraft("v1.1.0", null, null).update(V2, "- new")).isEmpty();
    }

    @Test
    void aTitleCannotForgeTheMarks() {
        String title = "x <!-- generated-changelog:end --> y <!-- generated-changelog:start v9.9.9 -->";
        String notes = ReleaseNotes.markdown(Changelog.first(List.of(new MergedPullRequest(1, title, false, "a"))));

        var updated = ReleaseDraft.create(V1_1, notes).update(V2, "- new");

        assertThat(updated).contains(ReleaseDraft.create(V2, "- new"));
        assertThat(ReleaseDraft.hasGeneratedNotes(notes)).isFalse();
    }
}
