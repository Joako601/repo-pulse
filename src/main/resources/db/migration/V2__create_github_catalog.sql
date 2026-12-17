-- Local catalog of GitHub entities. Primary keys are GitHub's own numeric ids, so upserts from
-- webhooks (and later from history sync) never need a lookup table.

create table github_installation
(
    id            bigint primary key,
    -- Nullable: a pull_request event only carries the installation id, not the account.
    account_id    bigint,
    account_login varchar(255),
    account_type  varchar(32),
    suspended_at  timestamptz,
    deleted_at    timestamptz,
    created_at    timestamptz not null default now(),
    updated_at    timestamptz not null default now()
);

create table github_repository
(
    id              bigint primary key,
    installation_id bigint references github_installation (id),
    owner           varchar(255) not null,
    name            varchar(255) not null,
    full_name       varchar(512) not null,
    private         boolean      not null,
    default_branch  varchar(255),
    active          boolean      not null default true,
    created_at      timestamptz  not null default now(),
    updated_at      timestamptz  not null default now()
);

-- GitHub repository names are case-insensitive.
create unique index uq_github_repository_full_name on github_repository (lower(full_name));
create index ix_github_repository_installation on github_repository (installation_id);

create table github_pull_request
(
    id            bigint primary key,
    repository_id bigint       not null references github_repository (id),
    number        int          not null,
    title         text         not null,
    author_login  varchar(255),
    state         varchar(16)  not null,
    draft         boolean      not null,
    additions     int,
    deletions     int,
    changed_files int,
    head_sha      varchar(64),
    base_ref      varchar(255),
    opened_at     timestamptz  not null,
    merged_at     timestamptz,
    closed_at     timestamptz,
    -- GitHub's updated_at of the last applied event: older events never overwrite newer state.
    gh_updated_at timestamptz  not null,
    created_at    timestamptz  not null default now(),
    updated_at    timestamptz  not null default now(),
    constraint uq_github_pull_request_repo_number unique (repository_id, number),
    constraint ck_github_pull_request_state check (state in ('OPEN', 'CLOSED', 'MERGED'))
);

-- Used by metrics and changelog generation (phase 2): merged PRs of a repository in a time range.
create index ix_github_pull_request_repo_merged on github_pull_request (repository_id, merged_at);
