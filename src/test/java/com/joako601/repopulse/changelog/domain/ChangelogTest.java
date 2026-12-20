package com.joako601.repopulse.changelog.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.joako601.repopulse.changelog.domain.Changelog.Commit;
import com.joako601.repopulse.changelog.domain.Changelog.MergedPullRequest;
import java.util.List;
import org.junit.jupiter.api.Test;

class ChangelogTest {

    private static final SemanticVersion V1 = SemanticVersion.parse("v1.0.0").orElseThrow();

    @Test
    void includesOnlyPullRequestsWhoseMergeIsAfterTheVersion() {
        var changelog = Changelog.since(V1, "c", List.of(commit("b", "a"), commit("c", "b")), List.of(
                pr(1, "feat: released already", "a"), pr(2, "fix: new", "b"), pr(3, "docs: new", "c"),
                pr(4, "feat: not completed by the import yet", null)));

        assertThat(changelog.changes()).extracting(Change::number).containsExactly(2, 3);
        assertThat(changelog.unlinkedCommits()).isZero();
        assertThat(changelog.nextVersion()).hasToString("Optional[v1.0.1]");
    }

    @Test
    void countsDirectPushesButNotTheCommitsInsideAMerge() {
        // a <- push <- merge, and merge also brings x and y from the pull request's branch
        var commits = List.of(commit("x", "a"), commit("y", "x"), commit("push", "a"), commit("merge", "push", "y"));

        var changelog = Changelog.since(V1, "merge", commits, List.of(pr(1, "feat: x", "merge")));

        assertThat(changelog.unlinkedCommits()).isEqualTo(1);
    }

    @Test
    void groupsBySectionInOrder() {
        var changelog = Changelog.first(List.of(pr(1, "Update stuff", "a"), pr(2, "perf: faster", "b"),
                pr(3, "fix: bug", "c"), pr(4, "feat: new", "d"), pr(5, "chore: deps", "e"),
                new MergedPullRequest(6, "refactor: rename", true, "f")));

        assertThat(changelog.sections().keySet()).containsExactly(Section.BREAKING_CHANGES, Section.FEATURES,
                Section.BUG_FIXES, Section.PERFORMANCE, Section.OTHER_CHANGES);
        assertThat(changelog.sections().get(Section.OTHER_CHANGES)).extracting(Change::number).containsExactly(1, 5);
    }

    @Test
    void firstVersionAndNothingToRelease() {
        assertThat(Changelog.first(List.of(pr(1, "feat!: start", "a"))).nextVersion()).hasToString("Optional[v0.1.0]");
        assertThat(Changelog.since(V1, "a", List.of(), List.of(pr(1, "feat: old", "a"))).nextVersion()).isEmpty();
    }

    private static MergedPullRequest pr(int number, String title, String mergeCommit) {
        return new MergedPullRequest(number, title, false, mergeCommit);
    }

    private static Commit commit(String sha, String... parents) {
        return new Commit(sha, List.of(parents));
    }
}
