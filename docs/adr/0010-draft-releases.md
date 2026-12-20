# 10. Keep a draft release instead of publishing

- Status: Accepted
- Date: 2026-12-18

## Context

Publishing creates a tag, can start deployments and notifies people. Deciding when to do it belongs to
the team, but writing the notes and choosing the number can be automated. GitHub's Contents permission,
the only one that allows writing releases, also allows changing code.

## Decision

- Keep one draft per repository with the notes and the next version. People review and publish it.
- Write only in the repositories listed in `RELEASES_REPOSITORIES`, which is empty by default.
- `GitHubReleases`, the only port that writes to releases, has no operation to publish, delete or
  change code.
- A merge records that an update is due; a job does it about 30 seconds later, one repository at a
  time with a lease. Merges in a row produce one update, and two workers never create two drafts.
- The generated notes sit between two HTML comments. Text around them is kept, a version changed by a
  person is kept, and removing the comments hands the draft over to people.
- The first comment also records the proposed version. Kept in the database it could disagree with
  GitHub after an interruption, and a proposal would be taken for a person's choice.
- The draft points to the exact commit its notes describe, always the last one of the main branch:
  GitHub may demand the Workflows permission for older ones.

## Consequences

- Nothing is released without a person, and the App works without this permission for everything else.
- Publishing a draft starts a new one at the next merge.
- If a merge webhook is lost, the draft includes that pull request only after the next merge.
- If someone publishes at the very moment of an update, the published notes can still change once.
