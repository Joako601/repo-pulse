package com.joako601.repopulse.ingestion.config;

import com.joako601.repopulse.ingestion.domain.RetryPolicy;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Inbox worker settings ({@code app.inbox.*}).
 *
 * @param workerEnabled turn the scheduled poller off (e.g. on instances that only receive webhooks)
 * @param pollInterval  pause between polling rounds when the inbox is empty
 * @param batchSize     maximum events processed per polling round
 * @param maxAttempts   attempts before an event is left as permanently failed
 * @param backoffBase   delay after the first failure; doubles on each further failure
 * @param backoffMax    upper bound for the retry delay
 */
@Validated
@ConfigurationProperties("app.inbox")
public record InboxProperties(
        @DefaultValue("true") boolean workerEnabled,
        @NotNull @DefaultValue("1s") Duration pollInterval,
        @Min(1) @DefaultValue("50") int batchSize,
        @Min(1) @DefaultValue("5") int maxAttempts,
        @NotNull @DefaultValue("10s") Duration backoffBase,
        @NotNull @DefaultValue("15m") Duration backoffMax) {

    public RetryPolicy retryPolicy() {
        return new RetryPolicy(maxAttempts, backoffBase, backoffMax);
    }
}
