-- Supports deleting finished webhooks once their retention period is over.
create index ix_webhook_inbox_finished on webhook_inbox (processed_at)
    where status in ('PROCESSED', 'IGNORED');
