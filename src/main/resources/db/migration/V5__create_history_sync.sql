-- Progress of the pull request history import, one row per repository. Each pass reads pull requests
-- from the most recently updated back to "since"; the first pass covers the configured history and
-- later ones only what changed, to recover webhooks that were never delivered.
create table github_history_sync
(
    repository_id   bigint primary key references github_repository (id) on delete cascade,
    data_since      timestamptz not null, -- history is imported from this moment on
    since           timestamptz not null, -- lower bound of the current pass
    pass_started_at timestamptz not null,
    cursor          text,                 -- next page of the current pass; null at its start
    attempts        int         not null default 0,
    next_run_at     timestamptz not null,
    -- Lease of the worker fetching a page. Also identifies it: a worker whose lease was taken over
    -- no longer matches this value and cannot save.
    locked_until    timestamptz,
    completed_at    timestamptz,          -- end of the last complete pass; null during the first one
    last_error      varchar(1000),
    created_at      timestamptz not null default now(),
    updated_at      timestamptz not null default now()
);

create index ix_github_history_sync_next_run on github_history_sync (next_run_at);
