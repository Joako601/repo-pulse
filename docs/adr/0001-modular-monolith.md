# 1. Modular monolith

- Status: Accepted
- Date: 2026-12-17

## Context

The platform will grow from labeling to metrics, changelogs and a health dashboard. These features
share data (repositories, pull requests) and GitHub access, are developed by a very small team, and
have no independent scaling needs. Without enforced boundaries a monolith tends to become a tangle.

## Decision

Build one deployable application split into modules, one per top-level package: `shared`,
`ingestion`, `github` and `labeling`. Spring Modulith enforces the boundaries:

- Each module declares its allowed dependencies in `package-info.java`.
- Only a module's base package and its named interfaces (e.g. `ingestion::events`) are visible to
  others.
- Modules react to each other through domain events. The one direct call is `labeling` using the
  public `GitHubApi` port.
- `ModularityTests` fails the build on any violation or cycle.

It is a single Gradle project: separate subprojects would add build ceremony without adding
guarantees beyond the ones the test already gives.

## Consequences

- One process to run, deploy and debug; database transactions work across a whole use case.
- New features are new modules that subscribe to existing events, without changing current ones.
- A module can be extracted into a service later, since its contract is already explicit.
- Boundaries are checked by a test, not by the compiler, so a violation shows up when tests run.
