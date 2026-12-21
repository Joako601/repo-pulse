package com.joako601.repopulse.health.adapters.web;

import com.joako601.repopulse.health.application.RepositoryHealthService;
import com.joako601.repopulse.shared.Period;
import com.joako601.repopulse.shared.RequestedPeriod;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.format.annotation.DateTimeFormat.ISO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read API for the health of a repository. Dates are whole days in UTC.
 */
@RestController
@RequestMapping("/api/v1/repositories")
@Tag(name = "Health")
@SecurityRequirement(name = "apiKey")
class HealthController {

    private final RepositoryHealthService health;
    private final Clock clock;

    HealthController(RepositoryHealthService health, Clock clock) {
        this.health = health;
        this.clock = clock;
    }

    @GetMapping("/{owner}/{repo}/health")
    @Operation(summary = "Health of a repository",
            description = "The period applies to past activity, like time to merge; the rest describes this moment. "
                    + "The overall status is the worst among the known indicators.")
    @ApiResponse(responseCode = "200", description = "OK")
    @ApiResponse(responseCode = "400", description = "Invalid period")
    @ApiResponse(responseCode = "401", description = "Missing or invalid API key")
    @ApiResponse(responseCode = "404", description = "The App has no access to the repository")
    @ApiResponse(responseCode = "503", description = "GitHub's rate limit is exhausted; see Retry-After")
    HealthResponse health(@PathVariable String owner, @PathVariable String repo,
            @Parameter(description = "First day; by default, 30 days before 'to'")
            @RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate from,
            @Parameter(description = "Day after the last one; by default, tomorrow. At most 366 days after 'from'")
            @RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate to) {
        Period period = RequestedPeriod.of(from, to, LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC));
        return HealthResponse.of(health.check(owner, repo, period), period);
    }
}
