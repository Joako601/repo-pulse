-- Reviews of a pull request, from webhooks and history import. The review text is not stored.
create table github_pull_request_review
(
    id              bigint primary key, -- GitHub's id
    pull_request_id bigint      not null references github_pull_request (id) on delete cascade,
    reviewer_login  varchar(255),       -- null when the account was deleted
    reviewer_is_bot boolean     not null,
    state           varchar(32) not null,
    submitted_at    timestamptz not null,
    created_at      timestamptz not null default now(),
    updated_at      timestamptz not null default now(),
    constraint ck_github_pull_request_review_state
        check (state in ('APPROVED', 'CHANGES_REQUESTED', 'COMMENTED', 'DISMISSED'))
);

create index ix_github_pull_request_review_pr on github_pull_request_review (pull_request_id, submitted_at);

-- First time the pull request stopped being a draft; null if it never was one (or is not known).
alter table github_pull_request
    add column ready_for_review_at timestamptz;

-- Metrics select pull requests by the period in which they were opened, merged or closed.
create index ix_github_pull_request_repo_opened on github_pull_request (repository_id, opened_at);
create index ix_github_pull_request_repo_closed on github_pull_request (repository_id, closed_at);
create index ix_github_pull_request_repo_open on github_pull_request (repository_id) where state = 'OPEN';
