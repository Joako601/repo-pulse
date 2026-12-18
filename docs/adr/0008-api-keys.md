# 8. API keys for the REST API

- Status: Accepted
- Date: 2026-12-18

## Context

The API exposes data about private repositories. For now its clients are scripts and internal tools,
not people.

## Decision

Clients send a key as `Authorization: Bearer <key>`. `API_KEYS` holds a name and the SHA-256 of each
key, never the key itself. Keys are long and random, so a slow password hash would add nothing.

Spring Security denies everything that is not explicitly allowed. The webhook keeps its own HMAC
authentication, and operational endpoints are protected by their separate port.

## Consequences

- Without configured keys, the API rejects every request.
- Each client can be identified in the logs and revoked separately. Doing so requires a restart.
- Every key can see all repositories. Per-person access needs signing in with GitHub, to be considered
  with the dashboard.
- There is no limit on requests per client.
