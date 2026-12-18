package com.joako601.repopulse.github.adapters.auth;

import java.time.Duration;
import java.time.Instant;

/**
 * An installation access token. GitHub issues them with a one-hour lifetime.
 */
record InstallationToken(String value, Instant expiresAt) {

    boolean isUsableAt(Instant now, Duration refreshSkew) {
        return now.plus(refreshSkew).isBefore(expiresAt);
    }

    @Override
    public String toString() {
        return "InstallationToken[value=***, expiresAt=" + expiresAt + "]";
    }
}
