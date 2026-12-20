package com.joako601.repopulse.changelog.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class SemanticVersionTest {

    @ParameterizedTest
    @CsvSource({
            "v1.4.2, true,  true,  v2.0.0",
            "v1.4.2, true,  false, v2.0.0",
            "v1.4.2, false, true,  v1.5.0",
            "v1.4.2, false, false, v1.4.3",
            "v0.4.2, true,  false, v0.5.0", // before 1.0.0 nothing is stable
            "v0.4.2, false, true,  v0.5.0",
            "v0.4.2, false, false, v0.4.3",
            "1.4.2,  false, true,  1.5.0",  // keeps the project's style
    })
    void nextVersion(String current, boolean breaking, boolean feature, String next) {
        assertThat(SemanticVersion.parse(current).orElseThrow().next(breaking, feature)).hasToString(next);
    }

    @ParameterizedTest
    @ValueSource(strings = { "v1.0.0-rc.1", "1.0.0+build", "v1.0", "v01.0.0", "release-1.0.0", "nightly", "",
            "v99999999999.0.0", "v1.0.0 " })
    void ignoresPrereleasesAndOtherTags(String tag) {
        assertThat(SemanticVersion.parse(tag)).isEmpty();
    }

    @Test
    void comparesNumerically() {
        assertThat(Stream.of("v1.9.0", "v1.10.0", "v0.99.99", "1.2.30").map(tag -> SemanticVersion.parse(tag).orElseThrow())
                .max(SemanticVersion::compareTo)).hasToString("Optional[v1.10.0]");
    }
}
