package com.joako601.repopulse.labeling.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.joako601.repopulse.shared.CommitType;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class TypeLabelTest {

    @ParameterizedTest
    @EnumSource(CommitType.class)
    void everyCommitTypeHasALabel(CommitType type) {
        assertThat(TypeLabel.of(type).label().name()).isEqualTo("type/" + type.name().toLowerCase());
    }
}
