package com.joako601.repopulse.github.domain;

/**
 * A GitHub App installation on a user or organization account. Account fields are unknown until an
 * {@code installation} event arrives (pull request events only carry the installation id).
 */
public record Installation(long id, Long accountId, String accountLogin, String accountType) {

    public static Installation idOnly(long id) {
        return new Installation(id, null, null, null);
    }
}
