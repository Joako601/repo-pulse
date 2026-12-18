package com.joako601.repopulse.labeling.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class SizeLabelTest {

    @ParameterizedTest(name = "{0} changed lines -> {1}")
    @CsvSource({
            "0, XS", "9, XS",
            "10, S", "49, S",
            "50, M", "249, M",
            "250, L", "999, L",
            "1000, XL", "250000, XL"
    })
    void classifiesByChangedLinesAtBoundaries(int changedLines, SizeLabel expected) {
        assertThat(SizeLabel.of(changedLines, 0)).isEqualTo(expected);
    }

    @Test
    void addsAdditionsAndDeletions() {
        assertThat(SizeLabel.of(5, 4)).isEqualTo(SizeLabel.XS);
        assertThat(SizeLabel.of(5, 5)).isEqualTo(SizeLabel.S);
    }

    @Test
    void doesNotOverflowOnHugeDiffs() {
        assertThat(SizeLabel.of(Integer.MAX_VALUE, Integer.MAX_VALUE)).isEqualTo(SizeLabel.XL);
    }

    @Test
    void labelNamesUseSizePrefix() {
        assertThat(SizeLabel.M.label().name()).isEqualTo("size/M");
    }

    @Test
    void rejectsNegativeCounts() {
        assertThatIllegalArgumentException().isThrownBy(() -> SizeLabel.of(-1, 0));
    }
}
