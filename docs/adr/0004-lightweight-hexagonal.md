# 4. Lightweight hexagonal architecture

- Status: Accepted
- Date: 2026-12-17

## Context

The rules (title parsing, sizes, retries, signatures) should be testable without Spring, a database
or GitHub. A strict hexagonal architecture, with an interface per use case and mappers everywhere,
would cost more than it gives at this size.

## Decision

Each module has three layers:

- `domain`: plain Java, no Spring or JPA.
- `application`: use cases as concrete classes, plus the ports they need.
- `adapters`: web, persistence, scheduling and GitHub implementations.

An interface exists only where there is a real boundary with the outside: the database
(`InboxStore`, `CatalogStore`) and GitHub (`GitHubApi`, `LabelGateway`). Use cases have none.

Persistence uses the tool that fits: SQL through `JdbcClient` for the inbox and the upserts, which
depend on PostgreSQL features, and JPA entities for reading the catalog.

## Consequences

- Domain tests run in milliseconds, and adapters can be replaced by fakes.
- Some types look alike on both sides of a boundary (`LabelDefinition` and `LabelInfo`). That
  duplication is what keeps the labeling rules independent from GitHub's API.
- The layers inside a module are a convention; only the boundaries between modules are enforced.
