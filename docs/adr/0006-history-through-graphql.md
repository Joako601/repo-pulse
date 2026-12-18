# 6. Import history through GraphQL, one page at a time

- Status: Accepted
- Date: 2026-12-18

## Context

Metrics need pull requests and reviews from before the App was installed. Over REST, reviews and line
counts take extra requests for every pull request. An import can take minutes, hit rate limits or be
interrupted by a deployment. GitHub also does not redeliver failed webhooks, so data received only
through them slowly drifts from reality.

## Decision

- Fetch pages of 50 pull requests with their reviews in one GraphQL query, most recently updated
  first, until one year back. Ordering by creation would miss old pull requests merged recently.
- Keep the progress of each repository in `github_history_sync` and store every page in the same
  transaction as the cursor of the next one.
- Claim a repository with a lease (`locked_until`) instead of a row lock, so that no transaction is
  open while calling GitHub. Progress is saved only if the lease is still the same.
- Read complete repositories again every 24 hours, but only what changed since the previous pass.
- Write straight to the catalog without publishing events, so importing never labels old pull requests.

## Consequences

- An import survives restarts and continues where it was; several instances can share the work.
- A lost webhook is repaired within a day. Labels it should have caused are not applied.
- Rate limits pause every import of that installation until the quota resets. Labeling uses the REST
  quota, which is separate.
- Only the first 100 reviews of a pull request are imported.
- Pull requests not updated in the year before the installation are unknown, so the number of open
  ones can be lower than on GitHub.
