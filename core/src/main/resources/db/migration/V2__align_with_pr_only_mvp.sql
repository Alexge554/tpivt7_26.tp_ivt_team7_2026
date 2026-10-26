-- V1 is already released. Preserve its checksum and migrate existing data explicitly.
alter table projects add column repo_full_name varchar(200);
update projects set repo_full_name = regexp_replace(
    regexp_replace(repo_url, '^https://github\.com/', ''), '(\.git)?/?$', '')
where repo_url ~ '^https://github\.com/[A-Za-z0-9-]+/[A-Za-z0-9._-]+/?$';
update projects set repo_full_name = repo_url
where repo_full_name is null and repo_url ~ '^[A-Za-z0-9-]+/[A-Za-z0-9._-]+$';

do $$ begin
    if exists (select 1 from projects where repo_full_name is null) then
        raise exception 'V2: projects without a valid GitHub repo_url require explicit mapping before migration; see docs/migration-v2.md';
    end if;
    if exists (select 1 from analyses where source = 'web' and
        (project_id is null or owner_id is null or repo_full_name is null or pr_number is null or head_sha is null)) then
        raise exception 'V2: legacy web analyses without project/PR metadata require archival or explicit backfill; see docs/migration-v2.md';
    end if;
    if exists (select 1 from sessions where expires_at <= created_at) then
        raise exception 'V2: sessions with expires_at <= created_at require correction before migration';
    end if;
end $$;

alter table projects alter column repo_full_name set not null;
alter table projects add constraint ck_projects_repo_format
    check (repo_full_name ~ '^[A-Za-z0-9-]+/[A-Za-z0-9._-]+$');
-- Keep repo_url for lossless migration of legacy data; the application no longer uses it.
create function keep_project_repository() returns trigger language plpgsql as $$
begin
    if new.repo_full_name is distinct from old.repo_full_name then
        raise exception 'Repository binding cannot be changed' using errcode = '23514';
    end if;
    return new;
end $$;
create trigger trg_project_repository_immutable before update on projects
    for each row execute function keep_project_repository();

alter table rules add column check_type varchar(6);
update rules set check_type = case when id in ('SEC-003', 'REL-002') then 'llm' else 'static' end;
alter table rules alter column check_type set not null;
alter table rules add constraint ck_rules_check_type check (check_type in ('static','llm'));

alter table analyses alter column llm_enabled set default false;
alter table analyses drop constraint ck_analyses_github_metadata;
alter table analyses add constraint ck_analyses_pr_metadata check (
    (source in ('web','github') and repo_full_name is not null and pr_number is not null and head_sha is not null)
    or (source = 'cli' and repo_full_name is null and pr_number is null and head_sha is null));
alter table analyses add constraint ck_analyses_web_project check (source <> 'web' or (project_id is not null and owner_id is not null));
alter table sessions add constraint ck_sessions_expiry check (expires_at > created_at);

drop index ix_projects_owner_last_analysis;
create index ix_projects_owner_last_analysis on projects (owner_id, last_analysis_at desc nulls last);
drop index ix_analyses_github_pr;
create index ix_analyses_github_pr on analyses (repo_full_name, pr_number) where source <> 'cli';
drop index ix_fixes_finding;
create index ix_fixes_finding on fixes (finding_id, created_at desc);
