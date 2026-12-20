-- Draft releases to update, one row per repository with releases enabled. The repository is known only
-- by its id: the catalog belongs to another module.
create table changelog_draft
(
    repository_id bigint primary key,
    release_id    bigint,                -- draft on GitHub; null before the first one
    requested_at  timestamptz not null,  -- last merge seen
    next_run_at   timestamptz,           -- null when the draft is up to date
    attempts      int         not null default 0,
    locked_until  timestamptz,           -- lease of the worker updating it; also identifies that worker
    last_error    varchar(1000),
    created_at    timestamptz not null default now(),
    updated_at    timestamptz not null default now()
);

create index ix_changelog_draft_next_run on changelog_draft (next_run_at) where next_run_at is not null;
