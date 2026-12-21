package com.joako601.repopulse.health.adapters.web;

import com.joako601.repopulse.health.application.RepositoryHealthService.Health;
import com.joako601.repopulse.health.domain.HealthStatus;
import com.joako601.repopulse.health.domain.Indicator;
import com.joako601.repopulse.health.domain.IndicatorType;
import com.joako601.repopulse.health.domain.IndicatorType.Area;
import com.joako601.repopulse.health.domain.IndicatorType.Unit;
import com.joako601.repopulse.health.domain.Threshold;
import com.joako601.repopulse.shared.Period;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

@Schema(name = "RepositoryHealth")
record HealthResponse(
        String repository,
        LocalDate from,
        @Schema(description = "Exclusive") LocalDate to,
        Instant checkedAt,
        @Schema(description = "The worst among the known indicators") HealthStatus status,
        List<IndicatorResponse> indicators) {

    static HealthResponse of(Health health, Period period) {
        return new HealthResponse(health.repository(), period.from(), period.to(), health.checkedAt(),
                health.report().status(), health.report().indicators().stream().map(IndicatorResponse::of).toList());
    }

    @Schema(name = "HealthIndicator")
    record IndicatorResponse(
            IndicatorType name,
            Area area,
            HealthStatus status,
            @Schema(description = "Null if unknown or not a number") Double value,
            @Schema(description = "Unit of the value and its thresholds") Unit unit,
            @Schema(description = "Null if not rated by a number") ThresholdResponse threshold,
            @Schema(description = "Why it is unknown, or what the value is made of") String detail) {

        static IndicatorResponse of(Indicator indicator) {
            return new IndicatorResponse(indicator.type(), indicator.type().area(), indicator.status(),
                    round(indicator.value()), indicator.type().unit(), ThresholdResponse.of(indicator.threshold()),
                    indicator.detail());
        }

        private static Double round(Double value) {
            return value == null ? null : Math.round(value * 100) / 100.0;
        }
    }

    @Schema(name = "HealthThreshold")
    record ThresholdResponse(
            double warning,
            double critical,
            @Schema(description = "Whether the value is worse above the limits, from them on, or below them")
            Threshold.Direction direction) {

        static ThresholdResponse of(Threshold threshold) {
            return threshold == null ? null
                    : new ThresholdResponse(threshold.warning(), threshold.critical(), threshold.direction());
        }
    }
}
