package com.joako601.repopulse.shared.events;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Retry of failed module listeners ({@code app.events.*}).
 *
 * @param resubmissionEnabled turn the scheduled resubmission off (tests drive it manually)
 * @param interval            how often failed publications are examined
 * @param maxAttempts         listener attempts before a publication is abandoned
 * @param backoffBase         wait after the first failure; doubles per further failure
 * @param backoffMax          upper bound for the wait
 */
@Validated
@ConfigurationProperties("app.events")
public record EventRetryProperties(
        @DefaultValue("true") boolean resubmissionEnabled,
        @NotNull @DefaultValue("30s") Duration interval,
        @Min(1) @DefaultValue("8") int maxAttempts,
        @NotNull @DefaultValue("30s") Duration backoffBase,
        @NotNull @DefaultValue("30m") Duration backoffMax) {
}
