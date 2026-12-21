# 11. Calculate repository health on request, with configurable limits

- Status: Accepted
- Date: 2026-12-21

## Context

Health combines data of two kinds. Pull requests and issues are needed over a period, and answering them
from GitHub each time would take many requests. The state of CI, dependency alerts and releases only
matters at the moment, and following it by webhook would mean storing copies that go stale. What counts
as healthy also differs from one team to another.

## Decision

- Issues are stored like pull requests: from webhooks, plus an import of the last year and a daily pass.
  Only their dates, state and author are kept, never the title or the text.
- An issue is answered by the first comment from someone other than its author or a bot.
- Each repository has one import per kind of data. A problem with issues does not hold back pull requests.
- CI, dependency alerts and the last release are read from GitHub on each request and not stored.
- Each number is rated with a warning and a critical limit from the configuration. The overall status is
  the worst one; there is no score, which would hide which part needs attention.
- What cannot be calculated is `UNKNOWN`, with the reason, and does not lower the overall status. That
  covers a missing permission, an import in progress and fewer than five cases.
- `health` uses the calculations of `metrics` and `changelog` through one public interface in each.

## Consequences

- Permissions can be granted one by one: without one, only its indicators are unknown.
- A request takes several calls to GitHub, so it answers in seconds. Releases, CI and alerts are asked for
  at the same time to shorten it. If the quota is exhausted, the whole request answers 503 instead of a
  status that would look better than it is.
- There is no history of the status: only its value now, or that of past activity by changing the period.
- Only the first 20 comments of each imported issue are read, so a later first response is missed.
- If the comment that answered an issue is deleted, the issue still counts as answered.
