package com.joako601.repopulse.ingestion.adapters.persistence;

import com.joako601.repopulse.ingestion.application.InboxStore;
import com.joako601.repopulse.ingestion.domain.IncomingWebhook;
import com.joako601.repopulse.ingestion.domain.InboxEvent;
import com.joako601.repopulse.ingestion.domain.InboxStatus;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Inbox persistence with plain SQL. JPA is deliberately not used here: the inbox relies on
 * PostgreSQL-specific statements ({@code ON CONFLICT DO NOTHING}, {@code FOR UPDATE SKIP LOCKED},
 * {@code jsonb}) that are clearer and cheaper as SQL than through an entity manager.
 */
@Repository
class JdbcInboxStore implements InboxStore {

    private static final int MAX_ERROR_LENGTH = 1000;

    private final JdbcClient jdbc;

    JdbcInboxStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean saveIfAbsent(IncomingWebhook webhook) {
        int inserted = jdbc.sql("""
                        insert into webhook_inbox (delivery_id, event_type, action, installation_id, payload)
                        values (:deliveryId, :eventType, :action, :installationId, cast(:payload as jsonb))
                        on conflict (delivery_id) do nothing
                        """)
                .param("deliveryId", webhook.deliveryId())
                .param("eventType", webhook.eventType())
                .param("action", webhook.action())
                .param("installationId", webhook.installationId())
                .param("payload", webhook.payloadJson())
                .update();
        return inserted == 1;
    }

    @Override
    public Optional<InboxEvent> claimNext(Instant now, int maxAttempts) {
        // SKIP LOCKED lets several workers (threads or instances) poll concurrently without
        // blocking each other or processing the same row twice.
        return jdbc.sql("""
                        select id, delivery_id, event_type, action, payload::text as payload, attempts
                        from webhook_inbox
                        where status in ('PENDING', 'FAILED')
                          and next_attempt_at <= :now
                          and attempts < :maxAttempts
                        order by next_attempt_at, id
                        limit 1
                        for update skip locked
                        """)
                .param("now", utc(now))
                .param("maxAttempts", maxAttempts)
                .query((rs, row) -> new InboxEvent(
                        rs.getLong("id"),
                        rs.getString("delivery_id"),
                        rs.getString("event_type"),
                        rs.getString("action"),
                        rs.getString("payload"),
                        rs.getInt("attempts")))
                .optional();
    }

    @Override
    public void markProcessed(long id, Instant processedAt) {
        finish(id, InboxStatus.PROCESSED, processedAt);
    }

    @Override
    public void markIgnored(long id, Instant processedAt) {
        finish(id, InboxStatus.IGNORED, processedAt);
    }

    private void finish(long id, InboxStatus status, Instant processedAt) {
        jdbc.sql("""
                        update webhook_inbox
                        set status = :status, processed_at = :processedAt, last_error = null
                        where id = :id
                        """)
                .param("status", status.name())
                .param("processedAt", utc(processedAt))
                .param("id", id)
                .update();
    }

    @Override
    public void markFailed(long id, int attempts, Instant nextAttemptAt, String error) {
        // No next attempt: 'infinity' keeps the row out of the claim query for good while the
        // column stays NOT NULL. An operator can re-queue it by resetting next_attempt_at.
        jdbc.sql("""
                        update webhook_inbox
                        set status = 'FAILED',
                            attempts = :attempts,
                            next_attempt_at = coalesce(:nextAttemptAt, 'infinity'::timestamptz),
                            last_error = :error
                        where id = :id and status in ('PENDING', 'FAILED')
                        """)
                .param("attempts", attempts)
                .param("nextAttemptAt", nextAttemptAt == null ? null : utc(nextAttemptAt), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("error", truncate(error))
                .param("id", id)
                .update();
    }

    @Override
    public int deleteFinishedBefore(Instant threshold, int limit) {
        return jdbc.sql("""
                        delete from webhook_inbox
                        where id in (
                            select id from webhook_inbox
                            where status in ('PROCESSED', 'IGNORED') and processed_at < :threshold
                            limit :limit
                        )
                        """)
                .param("threshold", utc(threshold))
                .param("limit", limit)
                .update();
    }

    private static OffsetDateTime utc(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }

    private static String truncate(String error) {
        if (error == null) {
            return null;
        }
        return error.length() <= MAX_ERROR_LENGTH ? error : error.substring(0, MAX_ERROR_LENGTH);
    }
}
