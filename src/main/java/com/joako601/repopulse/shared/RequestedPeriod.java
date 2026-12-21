package com.joako601.repopulse.shared;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/**
 * Applies the defaults and limits of the {@code from} and {@code to} parameters of the API.
 */
public final class RequestedPeriod {

    static final int DEFAULT_DAYS = 30;
    static final int MAX_DAYS = 366;
    /** GitHub did not exist before. */
    private static final LocalDate EARLIEST = LocalDate.of(2008, 1, 1);

    private RequestedPeriod() {
    }

    /** By default, the last 30 days including today. */
    public static Period of(LocalDate from, LocalDate to, LocalDate today) {
        LocalDate end = to != null ? to : today.plusDays(1);
        if (end.isBefore(EARLIEST) || end.isAfter(today.plusDays(MAX_DAYS))) {
            throw new InvalidPeriodException("'to' is out of range");
        }
        LocalDate start = from != null ? from : end.minusDays(DEFAULT_DAYS);
        if (!start.isBefore(end)) {
            throw new InvalidPeriodException("'from' must be before 'to', which is exclusive and defaults to tomorrow");
        }
        if (ChronoUnit.DAYS.between(start, end) > MAX_DAYS) {
            throw new InvalidPeriodException("The period cannot be longer than " + MAX_DAYS + " days");
        }
        return new Period(start, end);
    }

    public static final class InvalidPeriodException extends RuntimeException {

        InvalidPeriodException(String message) {
            super(message);
        }
    }
}
