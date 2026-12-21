package com.joako601.repopulse.metrics.domain;

import com.joako601.repopulse.shared.Period;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;

/**
 * Calendar unit of a trend.
 */
public enum Interval {
    /** Starts on Monday. */
    WEEK {
        @Override
        LocalDate startOfNext(LocalDate date) {
            return date.with(TemporalAdjusters.next(DayOfWeek.MONDAY));
        }
    },
    MONTH {
        @Override
        LocalDate startOfNext(LocalDate date) {
            return date.with(TemporalAdjusters.firstDayOfNextMonth());
        }
    };

    abstract LocalDate startOfNext(LocalDate date);

    /**
     * Divides the period at calendar boundaries. The first and last parts are shorter when the period
     * does not start or end at one, so the parts always add up to exactly the period.
     */
    public List<Period> split(Period period) {
        List<Period> parts = new ArrayList<>();
        LocalDate start = period.from();
        while (start.isBefore(period.to())) {
            LocalDate next = startOfNext(start);
            LocalDate end = next.isBefore(period.to()) ? next : period.to();
            parts.add(new Period(start, end));
            start = end;
        }
        return parts;
    }
}
