# 7. Metrics calculated on read

- Status: Accepted
- Date: 2026-12-18

## Context

Metrics could be kept up to date in their own tables by listening to events, or calculated from the
catalog when requested. Their definitions (what counts as a review, when a draft starts waiting) are
likely to change, and webhooks and imports keep correcting past data.

## Decision

The `metrics` module stores nothing. It reads a period through `PullRequestCatalog`, a public port of
the `github` module, and calculates in plain Java.

- Percentiles instead of averages, which a few forgotten pull requests would distort.
- The author's own reviews and those of bots do not count.
- Each response says whether the stored history covers the period.
- Metrics describe repositories. There are none per person, on purpose.

## Consequences

- There is no second copy to keep in sync, and changing a definition applies to all the history.
- The rules are tested without a database.
- Each request loads the pull requests of its period, which is why it is limited to 366 days. With
  tens of thousands per year in one repository, this decision should be reviewed.
