package com.joako601.repopulse.ingestion.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class RetryPolicyTest {

    private static final Instant NOW = Instant.parse("2026-12-01T00:00:00Z");
    private final RetryPolicy policy = new RetryPolicy(5, Duration.ofSeconds(10), Duration.ofSeconds(60));

    @ParameterizedTest
    @CsvSource({ "1, 10", "2, 20", "3, 40", "4, 60" })
    void backsOffExponentiallyUpToTheCap(int failedAttempts, long expectedSeconds) {
        assertThat(policy.nextAttemptAt(failedAttempts, NOW)).contains(NOW.plusSeconds(expectedSeconds));
    }

    @Test
    void givesUpAfterMaxAttempts() {
        assertThat(policy.nextAttemptAt(5, NOW)).isEmpty();
        assertThat(policy.nextAttemptAt(6, NOW)).isEmpty();
    }

    @Test
    void doesNotOverflowForHugeAttemptCounts() {
        var generous = new RetryPolicy(Integer.MAX_VALUE, Duration.ofSeconds(1), Duration.ofHours(1));

        assertThat(generous.delayAfter(1_000)).isEqualTo(Duration.ofHours(1));
    }

    @Test
    void rejectsInvalidConfiguration() {
        assertThatIllegalArgumentException().isThrownBy(() -> new RetryPolicy(0, Duration.ofSeconds(1), Duration.ofSeconds(1)));
        assertThatIllegalArgumentException().isThrownBy(() -> new RetryPolicy(3, Duration.ZERO, Duration.ofSeconds(1)));
        assertThatIllegalArgumentException().isThrownBy(() -> new RetryPolicy(3, Duration.ofSeconds(2), Duration.ofSeconds(1)));
    }
}
