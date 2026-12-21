package com.joako601.repopulse.github.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class IssueTest {

    private static final Instant OPENED = Instant.parse("2026-12-01T10:00:00Z");

    @ParameterizedTest
    @CsvSource(nullValues = "null", value = {
            "monalisa,      false, true",
            "octocat,       false, false",
            "OctoCat,       false, false",
            "hubot,         true,  false",
            "renovate[bot], false, false",
            "renovate[bot], true,  false",
            "null,          false, true"
    })
    void countsCommentsByOthersThatAreNotBots(String commenter, boolean commenterIsBot, boolean responds) {
        assertThat(issueBy("octocat").isRespondedBy(commenter, commenterIsBot)).isEqualTo(responds);
    }

    @Test
    void anyoneButABotRespondsToAnIssueWhoseAuthorWasDeleted() {
        Issue orphan = issueBy(null);

        assertThat(orphan.isRespondedBy("monalisa", false)).isTrue();
        assertThat(orphan.isRespondedBy("dependabot[bot]", false)).isFalse();
    }

    @ParameterizedTest
    @CsvSource({ "open, OPEN", "closed, CLOSED", "OPEN, OPEN" })
    void mapsGitHubState(String gitHubState, IssueState expected) {
        assertThat(IssueState.of(gitHubState)).isEqualTo(expected);
    }

    private static Issue issueBy(String author) {
        return new Issue(1, 1001, 3, author, false, IssueState.OPEN, null, OPENED, null, null, OPENED);
    }
}
