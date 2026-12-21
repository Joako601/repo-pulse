package com.joako601.repopulse.health.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import com.joako601.repopulse.health.domain.Threshold.Direction;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

class ThresholdTest {

    @ParameterizedTest
    @CsvSource({
            "ABOVE,    10, 20, 10,    GOOD",
            "ABOVE,    10, 20, 10.01, WARNING",
            "ABOVE,    10, 20, 20,    WARNING",
            "ABOVE,    10, 20, 20.01, CRITICAL",
            "AT_LEAST, 1,  5,  0,     GOOD",
            "AT_LEAST, 1,  5,  1,     WARNING",
            "AT_LEAST, 1,  5,  4,     WARNING",
            "AT_LEAST, 1,  5,  5,     CRITICAL",
            "BELOW,    80, 50, 80,    GOOD",
            "BELOW,    80, 50, 79.99, WARNING",
            "BELOW,    80, 50, 50,    WARNING",
            "BELOW,    80, 50, 49.99, CRITICAL" })
    void ratesEachSideOfTheLimits(Direction direction, double warning, double critical, double value, HealthStatus expected) {
        assertThat(new Threshold(warning, critical, direction).rate(value)).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource({ "ABOVE,20,10", "AT_LEAST,5,1", "BELOW,50,80" })
    void rejectsACriticalLimitMilderThanTheWarning(Direction direction, double warning, double critical) {
        assertThatIllegalArgumentException().isThrownBy(() -> new Threshold(warning, critical, direction));
    }

    @ParameterizedTest
    @EnumSource(Direction.class)
    void bothLimitsCanBeTheSame(Direction direction) {
        assertThatCode(() -> new Threshold(10, 10, direction)).doesNotThrowAnyException();
    }

    @Test
    void equalLimitsSkipTheWarning() {
        assertThat(new Threshold(3, 3, Direction.AT_LEAST).rate(3)).isEqualTo(HealthStatus.CRITICAL);
    }
}
