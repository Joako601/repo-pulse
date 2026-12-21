package com.joako601.repopulse.github.adapters.rest;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.joako601.repopulse.github.DependencyAlerts;
import com.joako601.repopulse.github.GitHubApiException;
import com.joako601.repopulse.shared.RepositoryRef;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;

/**
 * {@link DependencyAlerts} over the REST API.
 */
public class RestDependencyAlerts implements DependencyAlerts {

    static final int MAX_PAGES = 50;

    private final InstallationRestClient client;

    public RestDependencyAlerts(InstallationRestClient client) {
        this.client = client;
    }

    @Override
    public OpenAlerts open(RepositoryRef repository) {
        Map<Severity, Integer> bySeverity = new EnumMap<>(Severity.class);
        for (Severity severity : Severity.values()) {
            bySeverity.put(severity, 0);
        }
        InstallationRestClient.Pages<AlertResponse[]> result;
        try {
            result = client.getPages(repository.installationId(), AlertResponse[].class, MAX_PAGES,
                    "/repos/{owner}/{repo}/dependabot/alerts?state=open&per_page=100", repository.owner(), repository.name());
        } catch (GitHubApiException e) {
            if (isDisabled(e)) {
                return new OpenAlerts(false, bySeverity);
            }
            throw e;
        }
        if (result.truncated()) {
            // The rest could include the critical ones.
            throw new GitHubApiException(0, "Too many Dependabot alerts to read in " + repository.fullName());
        }
        result.pages().stream().flatMap(Arrays::stream)
                .map(alert -> severity(alert.vulnerability().severity()))
                .forEach(severity -> bySeverity.merge(severity, 1, Integer::sum));
        return new OpenAlerts(true, bySeverity);
    }

    private static Severity severity(String value) {
        try {
            return Severity.valueOf(value.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new GitHubApiException(200, "Unknown severity of a Dependabot alert: " + value, e);
        }
    }

    /** GitHub answers 403 both when alerts are turned off and when the App lacks the permission. */
    private static boolean isDisabled(GitHubApiException e) {
        return e.statusCode() == 403 && (e.getMessage().contains("alerts are disabled")
                || e.getMessage().contains("not available for archived repositories"));
    }

    record AlertResponse(@JsonProperty("security_vulnerability") Vulnerability vulnerability) {
    }

    record Vulnerability(String severity) {
    }
}
