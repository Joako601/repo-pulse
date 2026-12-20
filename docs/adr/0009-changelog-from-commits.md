# 9. Build changelogs from the commits since the last tag

- Status: Accepted
- Date: 2026-12-18

## Context

A changelog needs to know which pull requests are part of a version. Comparing merge dates with the
date of a release is ambiguous around it, and wrong when the release points to an older commit. GitHub
can generate notes by itself, but it groups by label, knows nothing about Conventional Commits and does
not propose a version.

## Decision

- The last version is the highest stable SemVer tag, whether or not it has a GitHub release.
- The pull requests included are those whose merge commit is among the commits GitHub reports between
  that tag and the main branch. Without a tag, all the imported ones, as version `v0.1.0`.
- Titles are read with the same rules as labels. A breaking change raises the major version (the minor
  one before 1.0.0), a feature the minor, and anything else the patch.
- Commits of the main branch without a known pull request are counted and shown, not hidden.
- Only the merge commit and whether a breaking change was announced are stored, never the description.
- Titles are written literally: no formatting, HTML or mentions, since anyone can open a pull request.

## Consequences

- The result matches the code that will be released, whatever the dates.
- Every request needs a few calls to GitHub. Answers that did not change come from the ETag cache.
- It needs the App's Contents permission.
- With rebase merges GitHub links only the last commit of a pull request, so the others count as not
  linked.
- The first version covers only the imported history, one year.
