package com.joako601.repopulse.github;

import com.joako601.repopulse.shared.RepositoryRef;
import java.util.Map;

/**
 * Public port to read Dependabot alerts from GitHub. It requires the App's "Dependabot alerts" permission.
 */
public interface DependencyAlerts {

    /**
     * @throws GitHubApiException with status 403 if the App lacks the permission
     * @throws GitHubRateLimitedException if the quota is exhausted
     */
    OpenAlerts open(RepositoryRef repository);

    /**
     * @param enabled    whether GitHub looks for vulnerable dependencies in the repository
     * @param bySeverity open alerts, with every severity present
     */
    record OpenAlerts(boolean enabled, Map<Severity, Integer> bySeverity) {
    }

    enum Severity {
        CRITICAL,
        HIGH,
        MEDIUM,
        LOW
    }
}
