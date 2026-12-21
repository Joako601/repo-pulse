package com.joako601.repopulse.metrics.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import com.joako601.repopulse.shared.Period;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class IntervalTest {

    @Test
    void weeksStartOnMondayAndAreCutToThePeriod() {
        // Wednesday 4 to Tuesday 17 (exclusive) of November 2026
        assertThat(Interval.WEEK.split(period("2026-11-04", "2026-11-17"))).containsExactly(
                period("2026-11-04", "2026-11-09"), period("2026-11-09", "2026-11-16"), period("2026-11-16", "2026-11-17"));
    }

    @Test
    void monthsCrossTheYear() {
        assertThat(Interval.MONTH.split(period("2026-11-15", "2027-02-01"))).containsExactly(
                period("2026-11-15", "2026-12-01"), period("2026-12-01", "2027-01-01"), period("2027-01-01", "2027-02-01"));
    }

    @Test
    void periodMustNotBeEmpty() {
        assertThatIllegalArgumentException().isThrownBy(() -> period("2026-11-04", "2026-11-04"));
    }

    private static Period period(String from, String to) {
        return new Period(LocalDate.parse(from), LocalDate.parse(to));
    }
}
