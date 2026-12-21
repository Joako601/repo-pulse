-- Issues, for their response times. Title and text are never stored.
create table github_issue
(
    id                bigint primary key,
    repository_id     bigint      not null references github_repository (id),
    number            int         not null,
    author_login      varchar(255),
    author_is_bot     boolean     not null,
    state             varchar(16) not null,
    state_reason      varchar(32),
    opened_at         timestamptz not null,
    closed_at         timestamptz,
    -- First comment by someone other than the author or a bot.
    first_response_at timestamptz,
    -- Deleted or transferred. The row stays, so that an event delivered late cannot bring the issue back.
    deleted_at        timestamptz,
    -- GitHub's updated_at of the last applied event: older events never overwrite newer state.
    gh_updated_at     timestamptz not null,
    created_at        timestamptz not null default now(),
    updated_at        timestamptz not null default now(),
    constraint uq_github_issue_repo_number unique (repository_id, number),
    constraint ck_github_issue_state check (state in ('OPEN', 'CLOSED'))
);

create index ix_github_issue_repo_opened on github_issue (repository_id, opened_at);
create index ix_github_issue_repo_open on github_issue (repository_id) where state = 'OPEN' and deleted_at is null;
