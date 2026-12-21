package com.joako601.repopulse.github.domain;

import java.time.Instant;
import java.util.Objects;

/**
 * Issue data kept for response times, without title or text.
 *
 * @param authorLogin     null if the account was deleted
 * @param stateReason     why it was closed, as GitHub reports it; null if unknown
 * @param firstResponseAt first comment by someone other than the author or a bot; null if none yet
 * @param gitHubUpdatedAt GitHub's {@code updated_at}; used to discard out-of-order events
 */
public record Issue(
        long id,
        long repositoryId,
        int number,
        String authorLogin,
        boolean authorIsBot,
        IssueState state,
        String stateReason,
        Instant openedAt,
        Instant closedAt,
        Instant firstResponseAt,
        Instant gitHubUpdatedAt) {

    public Issue {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(openedAt, "openedAt");
        Objects.requireNonNull(gitHubUpdatedAt, "gitHubUpdatedAt");
    }

    public Issue withFirstResponseAt(Instant at) {
        return new Issue(id, repositoryId, number, authorLogin, authorIsBot, state, stateReason, openedAt, closedAt, at,
                gitHubUpdatedAt);
    }

    /**
     * Whether a comment counts as a response: written by someone other than the author, and not by a bot.
     */
    public boolean isRespondedBy(String commenterLogin, boolean commenterIsBot) {
        return !commenterIsBot
                && (commenterLogin == null || !commenterLogin.endsWith("[bot]"))
                && (commenterLogin == null || !commenterLogin.equalsIgnoreCase(authorLogin));
    }
}
