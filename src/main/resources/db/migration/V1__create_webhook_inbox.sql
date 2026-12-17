-- Raw GitHub webhook deliveries, stored before any processing (inbox pattern).
-- delivery_id (X-GitHub-Delivery) is unique, so a redelivered or duplicated webhook is stored once.
create table webhook_inbox
(
    id              bigint generated always as identity primary key,
    delivery_id     varchar(64)  not null,
    event_type      varchar(64)  not null,
    action          varchar(64),
    installation_id bigint,
    payload         jsonb        not null,
    status          varchar(16)  not null default 'PENDING',
    attempts        int          not null default 0,
    last_error      varchar(1000),
    next_attempt_at timestamptz  not null default now(),
    received_at     timestamptz  not null default now(),
    processed_at    timestamptz,
    constraint uq_webhook_inbox_delivery unique (delivery_id),
    constraint ck_webhook_inbox_status check (status in ('PENDING', 'PROCESSED', 'FAILED', 'IGNORED')),
    constraint ck_webhook_inbox_attempts check (attempts >= 0)
);

-- Partial index: the worker only ever looks for rows that are still waiting to be (re)processed.
create index ix_webhook_inbox_ready on webhook_inbox (next_attempt_at)
    where status in ('PENDING', 'FAILED');

comment on table webhook_inbox is 'GitHub webhook deliveries awaiting or after asynchronous processing';
comment on column webhook_inbox.delivery_id is 'X-GitHub-Delivery header; idempotency key';
comment on column webhook_inbox.next_attempt_at is 'Earliest time the worker may pick the row up again (retry backoff)';
