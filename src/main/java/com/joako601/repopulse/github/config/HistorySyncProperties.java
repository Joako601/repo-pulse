package com.joako601.repopulse.github.config;

import com.joako601.repopulse.shared.ExponentialBackoff;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Pull request and issue history import ({@code app.history.*}).
 *
 * @param enabled        turn the scheduled import off (e.g. on instances that only receive webhooks)
 * @param pollInterval   pause between rounds
 * @param pagesPerRound  maximum pages fetched per round
 * @param window         how far back the first import of a repository goes
 * @param pageSize       pull requests or issues per request (GitHub allows at most 100)
 * @param resyncInterval how often a complete repository is read again for changes whose webhook was lost
 * @param resyncOverlap  how much each of those passes overlaps the previous one
 * @param lease          time a worker has to fetch and store one page before another may take over
 * @param backoffBase    delay after the first failure; doubles on each further failure
 * @param backoffMax     upper bound for the retry delay
 */
@Validated
@ConfigurationProperties("app.history")
public record HistorySyncProperties(
        @DefaultValue("true") boolean enabled,
        @NotNull @DefaultValue("5s") Duration pollInterval,
        @Min(1) @DefaultValue("20") int pagesPerRound,
        @NotNull @DefaultValue("365d") Duration window,
        @Min(1) @Max(100) @DefaultValue("50") int pageSize,
        @NotNull @DefaultValue("24h") Duration resyncInterval,
        @NotNull @DefaultValue("1h") Duration resyncOverlap,
        @NotNull @DefaultValue("5m") Duration lease,
        @NotNull @DefaultValue("1m") Duration backoffBase,
        @NotNull @DefaultValue("6h") Duration backoffMax) {

    public ExponentialBackoff backoff() {
        return new ExponentialBackoff(backoffBase, backoffMax);
    }
}
