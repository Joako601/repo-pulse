package com.joako601.repopulse.health.domain;

/** From least to most serious, so that the worst of several is the maximum. */
public enum HealthStatus {
    /** It could not be calculated; it never counts against the repository. */
    UNKNOWN,
    GOOD,
    WARNING,
    CRITICAL
}
