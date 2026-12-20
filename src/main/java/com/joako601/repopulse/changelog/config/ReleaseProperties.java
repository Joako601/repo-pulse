package com.joako601.repopulse.changelog.config;

import com.joako601.repopulse.shared.ExponentialBackoff;
import com.joako601.repopulse.shared.RepositoryRef;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Draft releases ({@code app.releases.*}).
 *
 * @param repositories        where to write draft releases: {@code owner/repo}, or {@code owner/*} for all
 *                            of an owner's. Empty by default: nothing is written anywhere
 * @param enabled             turn the scheduled update off (e.g. on instances that only receive webhooks)
 * @param pollInterval        pause between rounds
 * @param delay               wait after a merge, to gather others that follow
 * @param importCheckInterval how often to check whether the history import has finished
 * @param lease               time a worker has for one update before another may take over
 * @param backoffBase         delay after the first failure; doubles on each further failure
 * @param backoffMax          upper bound for the retry delay
 */
@Validated
@ConfigurationProperties("app.releases")
public record ReleaseProperties(
        @DefaultValue List<@Pattern(regexp = "[\\w.-]+/([\\w.-]+|\\*)", message = "must be owner/repo or owner/*") String> repositories,
        @DefaultValue("true") boolean enabled,
        @NotNull @DefaultValue("5s") Duration pollInterval,
        @NotNull @DefaultValue("30s") Duration delay,
        @NotNull @DefaultValue("1m") Duration importCheckInterval,
        @NotNull @DefaultValue("15m") Duration lease,
        @NotNull @DefaultValue("1m") Duration backoffBase,
        @NotNull @DefaultValue("6h") Duration backoffMax) {

    /** Names are case-insensitive on GitHub. */
    public boolean isEnabledFor(RepositoryRef repository) {
        return repositories.stream().anyMatch(entry -> entry.equalsIgnoreCase(repository.fullName())
                || entry.equalsIgnoreCase(repository.owner() + "/*"));
    }

    public ExponentialBackoff backoff() {
        return new ExponentialBackoff(backoffBase, backoffMax);
    }
}
