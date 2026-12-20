package com.joako601.repopulse.changelog.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.joako601.repopulse.changelog.domain.Changelog.MergedPullRequest;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class ReleaseNotesTest {

    @Test
    void writesSectionsWithScopes() {
        var changes = List.of(Change.of(12, "feat(api): add search", false), Change.of(13, "fix: crash on start", false),
                Change.of(14, "feat(api)!: drop v1", true));

        assertThat(ReleaseNotes.markdown(new Changelog(null, changes, 2))).isEqualTo("""
                ## Breaking changes

                - **api:** drop v1 (#14)

                ## Features

                - **api:** add search (#12)

                ## Bug fixes

                - crash on start (#13)

                _2 commits are not linked to a pull request._""");
    }

    @Test
    void showsHostileTitlesLiterally() {
        var notes = ReleaseNotes.markdown(Changelog.first(List.of(new MergedPullRequest(1,
                "feat: ![x](https://evil.example/p.png) <img src=x> @octo-org/all `code` <!-- note -->", false, "a"))));

        assertThat(notes).contains("!\\[x\\](https://evil.example/p.png) \\<img src=x\\> @\u200Bocto-org/all \\`code\\`")
                .doesNotContain("<!-- note -->");
    }

    @Test
    void cutsAListThatGitHubWouldReject() {
        var changes = IntStream.range(0, 2_000).mapToObj(n -> Change.of(n, "fix: " + "x".repeat(100), false)).toList();

        assertThat(ReleaseNotes.markdown(new Changelog(null, changes, null)))
                .hasSizeLessThan(ReleaseNotes.MAX_LENGTH + 100)
                .endsWith(")\n\n_This list was cut because it is too long._");
    }
}
