-- The history import now covers issues too: one row per repository and kind of data, each with its own
-- progress. Existing rows are pull request imports. The scheduled job adds the missing issue rows.
alter table github_history_sync add column kind varchar(16) not null default 'PULL_REQUESTS';
alter table github_history_sync alter column kind drop default;
alter table github_history_sync add constraint ck_github_history_sync_kind check (kind in ('PULL_REQUESTS', 'ISSUES'));
alter table github_history_sync drop constraint github_history_sync_pkey;
alter table github_history_sync add primary key (repository_id, kind);
