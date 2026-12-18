# 5. Schema managed by Flyway

- Status: Accepted
- Date: 2026-12-17

## Context

Hibernate can create or update the schema from the entities, but it cannot express everything we
use (partial indexes, check constraints, `jsonb`), and its automatic changes are neither reviewable
nor safe in production.

## Decision

- The schema is defined only by versioned SQL in `src/main/resources/db/migration`, applied at
  startup.
- Hibernate runs with `ddl-auto=validate`: if an entity and the schema disagree, the application
  does not start.
- Spring Modulith's `event_publication` table is also a migration, copied from the DDL the library
  ships.
- A migration that has been applied is never edited; changes go in a new one.

## Consequences

- Every schema change is reviewed as code and is the same in tests, local and production, because
  tests run the real migrations on PostgreSQL.
- Upgrading Spring Modulith requires comparing its DDL with ours.
- PostgreSQL stays on version 18, the newest one the bundled Flyway is verified against.
