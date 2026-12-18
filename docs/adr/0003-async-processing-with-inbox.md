# 3. Asynchronous processing with an inbox

- Status: Accepted
- Date: 2026-12-17

## Context

GitHub expects a webhook response within 10 seconds, does not retry failed deliveries on its own,
and may deliver the same event more than once. Labeling takes several API calls that can be slow,
rate-limited or fail.

## Decision

Use two levels of persistence, each with its own retries:

1. **Inbox** (`webhook_inbox`). The endpoint verifies the signature, stores the raw payload with
   `INSERT ... ON CONFLICT (delivery_id) DO NOTHING` and returns 202. A scheduled worker claims due
   rows with `FOR UPDATE SKIP LOCKED`, translates them into domain events and marks them.
2. **Event publication registry** (`event_publication`, Spring Modulith). Publishing stores one
   entry per listener in the same transaction that marks the inbox row as processed. Listeners run
   after commit; the failed ones are resubmitted with exponential backoff, then abandoned.

The worker records a failure outside the transaction that failed, because that one is rolled back.
A payload that can never be translated fails permanently at once, without retries.

Labeling re-reads the pull request from GitHub instead of trusting the event, and the catalog
discards pull request data older than what it has, so event order does not matter. The labeling
listener holds no database transaction while it calls GitHub.

No message broker: PostgreSQL is already required and the expected volume is far below its limits.

## Consequences

- An accepted webhook is never lost, and a GitHub outage only delays labels.
- Delivery to listeners is at least once, so every listener must be idempotent.
- Several instances can run the worker at the same time.
- Polling adds up to one second of latency.
- Processed webhooks are deleted after 30 days. Failed ones are kept, with their payload, until
  someone looks into them.
