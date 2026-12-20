-- What changelogs need to know about a pull request.
alter table github_pull_request
    add column merge_commit_sha varchar(64),                    -- null until merged
    add column breaking_change  boolean not null default false; -- announced in its title or body

-- Read the whole history again to fill the new columns of the pull requests already stored. Until
-- that ends, the history counts as incomplete.
update github_history_sync
set since = data_since, cursor = null, completed_at = null, attempts = 0, locked_until = null, next_run_at = now();
