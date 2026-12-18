package com.joako601.repopulse.metrics.adapters.web;

import com.joako601.repopulse.metrics.domain.Interval;
import java.util.Locale;
import org.springframework.core.convert.converter.Converter;
import org.springframework.stereotype.Component;

/** Accepts {@code interval=week} in any case; Spring only matches the exact constant name. */
@Component
class IntervalConverter implements Converter<String, Interval> {

    @Override
    public Interval convert(String value) {
        return Interval.valueOf(value.strip().toUpperCase(Locale.ROOT));
    }
}
