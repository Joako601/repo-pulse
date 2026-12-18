package com.joako601.repopulse.github.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class PullRequestStateTest {

    @ParameterizedTest
    @CsvSource({
            "open,   false, OPEN",
            "closed, false, CLOSED",
            "closed, true,  MERGED",
            "OPEN,   false, OPEN"
    })
    void mapsGitHubStateAndMergedFlag(String gitHubState, boolean merged, PullRequestState expected) {
        assertThat(PullRequestState.of(gitHubState, merged)).isEqualTo(expected);
    }
}
