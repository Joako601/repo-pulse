# 2. GitHub App instead of a personal access token

- Status: Accepted
- Date: 2026-12-17

## Context

The service needs to receive webhooks from, and write labels to, repositories of several accounts.
A personal access token acts as a person: its permissions follow that person's, it shares one rate
limit across everything, and it stops working when they leave.

## Decision

Authenticate as a GitHub App:

1. Sign a short-lived JWT (RS256) with the App's private key. `iat` is set 60 seconds in the past
   to tolerate clock drift and `exp` 9 minutes ahead, so the lifetime is GitHub's 10-minute maximum.
2. Exchange it for an installation token, valid for one hour, limited to that installation.
3. Cache the token in memory per installation and renew it 5 minutes before it expires.

The JWT and the PKCS#1 key parsing use only the JDK: the token has one fixed header and three
claims, which does not justify a dependency.

## Consequences

- Minimal permissions, granted and revoked per installation by each account's owner.
- Every installation has its own rate limit, and webhooks are configured once, in the App.
- Actions appear as made by the App's bot, not by a person.
- The private key is the critical secret. It comes from the environment and is never logged.
- Each instance keeps its own token cache. GitHub allows several valid tokens at the same time.
