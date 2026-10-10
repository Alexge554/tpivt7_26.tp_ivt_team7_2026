-- Initial schema: table and column definitions generated from the JPA entities.
-- Defaults, generated values, constraints, indexes and triggers follow the DB specification.

create table analyses (
    files_done integer not null default 0,
    files_total integer not null default 0,
    llm_available boolean,
    llm_cache_hits integer not null default 0,
    llm_consent boolean not null default false,
    llm_enabled boolean not null default true,
    llm_requests integer not null default 0,
    pr_number integer,
    llm_provider_kind varchar(5) check ((llm_provider_kind in ('cloud','local'))),
    source varchar(6) not null check ((source in ('web','cli','github'))),
    stage varchar(6) check ((stage in ('ingest','parse','rules','llm','report'))),
    code_deleted_at timestamptz,
    created_at timestamptz not null default now(),
    expires_at timestamptz not null default now() + interval '90 days',
    finished_at timestamptz,
    started_at timestamptz,
    status varchar(9) not null default 'queued' check ((status in ('queued','running','completed','failed','cancelled'))),
    id uuid not null default gen_random_uuid(),
    owner_id uuid,
    project_id uuid,
    error_code varchar(50),
    repo_full_name varchar(200),
    error_message text,
    head_sha char(40),
    settings jsonb not null,
    summary jsonb not null default '{}'::jsonb,
    versions jsonb not null default '{}'::jsonb,
    primary key (id)
);

create table analysis_files (
    size_bytes bigint not null,
    status varchar(8) not null check ((status in ('analyzed','skipped'))),
    platform varchar(10) check ((platform in ('java','ts_backend','react','angular'))),
    analysis_id uuid not null,
    id uuid not null default gen_random_uuid(),
    skip_reason varchar(20) check ((skip_reason in ('file_too_large','parse_error','unsupported_encoding','excluded'))),
    path varchar(1024) not null,
    sha256 char(64),
    storage_key text,
    primary key (id),
    constraint uk_analysis_files_analysis_path unique (analysis_id, path)
);

create table feedback (
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    type varchar(14) not null check ((type in ('false_positive','fixed'))),
    author_id uuid,
    finding_id uuid not null unique,
    id uuid not null default gen_random_uuid(),
    comment varchar(500),
    primary key (id)
);

create table findings (
    confidence numeric(3,2) not null default 1.00,
    line_end integer not null,
    line_start integer not null,
    severity_rank smallint generated always as (
        case severity
            when 'CRITICAL' then 1
            when 'HIGH' then 2
            when 'MEDIUM' then 3
            when 'LOW' then 4
            when 'INFO' then 5
        end
    ) stored not null,
    suppressed boolean not null default false,
    verified boolean,
    created_at timestamptz not null default now(),
    severity varchar(8) not null check ((severity in ('CRITICAL','HIGH','MEDIUM','LOW','INFO'))),
    rule_id varchar(10) not null,
    analysis_id uuid not null,
    file_id uuid not null,
    id uuid not null default gen_random_uuid(),
    snippet varchar(200) not null,
    fingerprint char(64) not null,
    message text not null,
    recommendation text not null,
    suggested_fix text,
    primary key (id),
    constraint uk_findings_analysis_rule_file_line unique (analysis_id, rule_id, file_id, line_start)
);

create table fixes (
    created_at timestamptz not null default now(),
    status varchar(12) not null check ((status in ('verified','not_fixed','apply_failed'))),
    finding_id uuid not null,
    id uuid not null default gen_random_uuid(),
    requested_by uuid,
    prompt_version varchar(20) not null,
    llm_model varchar(100) not null,
    diff text,
    message text not null,
    primary key (id)
);

create table llm_cache (
    hit_count integer not null default 0,
    created_at timestamptz not null default now(),
    expires_at timestamptz not null default now() + interval '30 days',
    last_hit_at timestamptz,
    purpose varchar(8) not null check ((purpose in ('verify','llm_rule','explain','fix'))),
    rule_id varchar(10) not null,
    prompt_version varchar(20) not null,
    model varchar(100) not null,
    cache_key char(64) not null,
    response jsonb not null,
    primary key (cache_key)
);

create table pr_comments (
    pr_number integer not null,
    kind varchar(7) not null check ((kind in ('inline','summary'))),
    created_at timestamptz not null default now(),
    github_comment_id bigint not null,
    updated_at timestamptz not null default now(),
    id uuid not null default gen_random_uuid(),
    last_analysis_id uuid,
    repo_full_name varchar(200) not null,
    fingerprint char(64),
    primary key (id),
    constraint uk_pr_comments_github_comment_id unique (github_comment_id)
);

create table projects (
    created_at timestamptz not null default now(),
    last_analysis_at timestamptz,
    updated_at timestamptz not null default now(),
    id uuid not null default gen_random_uuid(),
    owner_id uuid not null,
    name varchar(100) not null,
    repo_url text,
    settings jsonb not null default '{}'::jsonb,
    primary key (id)
);

create table rules (
    enabled_by_default boolean not null default true,
    stage smallint not null,
    default_severity varchar(8) not null check ((default_severity in ('CRITICAL','HIGH','MEDIUM','LOW','INFO'))),
    id varchar(10) not null,
    spec_version varchar(10) not null,
    category varchar(16) not null check ((category in ('Security','Reliability','Performance','Maintainability'))),
    cwe varchar(50),
    title varchar(200) not null,
    docs jsonb not null default '{}'::jsonb,
    platforms text[] not null,
    primary key (id)
);

create table sessions (
    created_at timestamptz not null default now(),
    expires_at timestamptz not null default now() + interval '14 days',
    revoked_at timestamptz,
    id uuid not null default gen_random_uuid(),
    user_id uuid not null,
    token_hash char(64) not null,
    primary key (id),
    constraint uk_sessions_token_hash unique (token_hash)
);

create table suppressions (
    created_at timestamptz not null default now(),
    rule_id varchar(10) not null,
    created_by uuid,
    id uuid not null default gen_random_uuid(),
    project_id uuid not null,
    source_feedback_id uuid unique,
    comment varchar(500),
    fingerprint char(64) not null,
    primary key (id),
    constraint uk_suppressions_project_rule_fingerprint unique (project_id, rule_id, fingerprint)
);

create table users (
    created_at timestamptz not null default now(),
    github_id bigint not null,
    last_login_at timestamptz,
    id uuid not null default gen_random_uuid(),
    login varchar(39) not null,
    avatar_url text,
    name varchar(255),
    primary key (id),
    constraint uk_users_github_id unique (github_id)
);

create table webhook_deliveries (
    received_at timestamptz not null default now(),
    analysis_id uuid unique,
    delivery_id uuid not null,
    action varchar(50),
    event varchar(50) not null,
    primary key (delivery_id)
);

-- Relationships and deletion policies.
alter table analysis_files
    add constraint uk_analysis_files_analysis_id unique (analysis_id, id);

alter table sessions
    add constraint fk_sessions_user foreign key (user_id) references users (id) on delete cascade;
alter table projects
    add constraint fk_projects_owner foreign key (owner_id) references users (id) on delete restrict;
alter table analyses
    add constraint fk_analyses_owner foreign key (owner_id) references users (id) on delete restrict,
    add constraint fk_analyses_project foreign key (project_id) references projects (id) on delete cascade;
alter table analysis_files
    add constraint fk_analysis_files_analysis foreign key (analysis_id) references analyses (id) on delete cascade;
alter table findings
    add constraint fk_findings_analysis foreign key (analysis_id) references analyses (id) on delete cascade,
    add constraint fk_findings_file foreign key (analysis_id, file_id)
        references analysis_files (analysis_id, id) on delete cascade,
    add constraint fk_findings_rule foreign key (rule_id) references rules (id) on delete restrict;
alter table feedback
    add constraint fk_feedback_finding foreign key (finding_id) references findings (id) on delete cascade,
    add constraint fk_feedback_author foreign key (author_id) references users (id) on delete set null;
alter table fixes
    add constraint fk_fixes_finding foreign key (finding_id) references findings (id) on delete cascade,
    add constraint fk_fixes_requested_by foreign key (requested_by) references users (id) on delete set null;
alter table suppressions
    add constraint fk_suppressions_project foreign key (project_id) references projects (id) on delete cascade,
    add constraint fk_suppressions_rule foreign key (rule_id) references rules (id) on delete restrict,
    add constraint fk_suppressions_feedback foreign key (source_feedback_id) references feedback (id) on delete set null,
    add constraint fk_suppressions_created_by foreign key (created_by) references users (id) on delete set null;
alter table llm_cache
    add constraint fk_llm_cache_rule foreign key (rule_id) references rules (id) on delete cascade;
alter table webhook_deliveries
    add constraint fk_webhook_deliveries_analysis foreign key (analysis_id) references analyses (id) on delete set null;
alter table pr_comments
    add constraint fk_pr_comments_analysis foreign key (last_analysis_id) references analyses (id) on delete set null;

-- Validate data even when it is written outside the application.
alter table users
    add constraint ck_users_github_id_positive check (github_id > 0),
    add constraint ck_users_login_not_blank check (login ~ '[^[:space:]]');

alter table sessions
    add constraint ck_sessions_token_hash check (token_hash ~ '^[0-9a-f]{64}$');

alter table projects
    add constraint ck_projects_name_not_blank check (name ~ '[^[:space:]]'),
    add constraint ck_projects_settings_object check (jsonb_typeof(settings) = 'object');

alter table analyses
    add constraint ck_analyses_file_counts
        check (files_total >= 0 and files_done >= 0 and files_done <= files_total),
    add constraint ck_analyses_llm_counts
        check (llm_requests >= 0 and llm_cache_hits >= 0),
    add constraint ck_analyses_queued_stage check (status <> 'queued' or stage is null),
    add constraint ck_analyses_error_status
        check ((status = 'failed') = (error_code is not null)),
    add constraint ck_analyses_finished_status
        check ((status in ('completed', 'failed', 'cancelled')) = (finished_at is not null)),
    add constraint ck_analyses_started_at check (started_at >= created_at),
    add constraint ck_analyses_finished_at check (finished_at >= started_at),
    add constraint ck_analyses_github_metadata check (
        (source = 'github' and repo_full_name is not null and pr_number is not null and head_sha is not null)
        or
        (source <> 'github' and repo_full_name is null and pr_number is null and head_sha is null)
    ),
    add constraint ck_analyses_pr_number check (pr_number > 0),
    add constraint ck_analyses_head_sha check (head_sha ~ '^[0-9a-f]{40}$'),
    add constraint ck_analyses_repo_not_blank
        check (repo_full_name is null or repo_full_name ~ '[^[:space:]]'),
    add constraint ck_analyses_llm_provider check (not llm_enabled or llm_provider_kind is not null),
    add constraint ck_analyses_llm_consent
        check (not (source = 'web' and llm_enabled and llm_provider_kind = 'cloud') or llm_consent),
    add constraint ck_analyses_settings_object check (jsonb_typeof(settings) = 'object'),
    add constraint ck_analyses_versions_object check (jsonb_typeof(versions) = 'object'),
    add constraint ck_analyses_summary_object check (jsonb_typeof(summary) = 'object');

alter table analysis_files
    add constraint ck_analysis_files_size check (size_bytes >= 0),
    add constraint ck_analysis_files_path_not_blank check (path ~ '[^[:space:]]'),
    add constraint ck_analysis_files_relative_path
        check (path !~ '(^[/\\]|^[A-Za-z]:|(^|[/\\])\.\.([/\\]|$))'),
    add constraint ck_analysis_files_skip_reason
        check ((status = 'skipped') = (skip_reason is not null)),
    add constraint ck_analysis_files_platform check (status <> 'analyzed' or platform is not null),
    add constraint ck_analysis_files_sha256 check (sha256 ~ '^[0-9a-f]{64}$');

alter table rules
    add constraint ck_rules_id check (id ~ '^(SEC|REL|PERF|MNT)-[0-9]{3}$'),
    add constraint ck_rules_category_prefix check (
        split_part(id, '-', 1) = case category
            when 'Security' then 'SEC'
            when 'Reliability' then 'REL'
            when 'Performance' then 'PERF'
            when 'Maintainability' then 'MNT'
        end
    ),
    add constraint ck_rules_title_not_blank check (title ~ '[^[:space:]]'),
    add constraint ck_rules_stage check (stage between 1 and 3),
    add constraint ck_rules_platforms check (
        cardinality(platforms) > 0
        and array_ndims(platforms) = 1
        and array_position(platforms, null) is null
        and platforms <@ array['java', 'ts_backend', 'react', 'angular']::text[]
    ),
    add constraint ck_rules_spec_version_not_blank check (spec_version ~ '[^[:space:]]'),
    add constraint ck_rules_docs_object check (jsonb_typeof(docs) = 'object');

alter table findings
    add constraint ck_findings_lines check (line_start >= 1 and line_end >= line_start),
    add constraint ck_findings_confidence check (confidence between 0 and 1),
    add constraint ck_findings_message_not_blank check (message ~ '[^[:space:]]'),
    add constraint ck_findings_fingerprint check (fingerprint ~ '^[0-9a-f]{64}$');

alter table suppressions
    add constraint ck_suppressions_fingerprint check (fingerprint ~ '^[0-9a-f]{64}$');

alter table fixes
    add constraint ck_fixes_diff check (status = 'apply_failed' or diff is not null),
    add constraint ck_fixes_message_not_blank check (message ~ '[^[:space:]]'),
    add constraint ck_fixes_model_not_blank check (llm_model ~ '[^[:space:]]'),
    add constraint ck_fixes_prompt_version_not_blank check (prompt_version ~ '[^[:space:]]');

alter table llm_cache
    add constraint ck_llm_cache_key check (cache_key ~ '^[0-9a-f]{64}$'),
    add constraint ck_llm_cache_hit_count check (hit_count >= 0),
    add constraint ck_llm_cache_model_not_blank check (model ~ '[^[:space:]]'),
    add constraint ck_llm_cache_prompt_version_not_blank check (prompt_version ~ '[^[:space:]]'),
    add constraint ck_llm_cache_response_object check (jsonb_typeof(response) = 'object');

alter table webhook_deliveries
    add constraint ck_webhook_deliveries_event_not_blank check (event ~ '[^[:space:]]');

alter table pr_comments
    add constraint ck_pr_comments_pr_number check (pr_number > 0),
    add constraint ck_pr_comments_github_comment_id check (github_comment_id > 0),
    add constraint ck_pr_comments_repo_not_blank check (repo_full_name ~ '[^[:space:]]'),
    add constraint ck_pr_comments_fingerprint check (fingerprint ~ '^[0-9a-f]{64}$'),
    add constraint ck_pr_comments_kind_fingerprint
        check ((kind = 'inline') = (fingerprint is not null));

-- Expression and partial indexes express uniqueness not present in the JPA annotations.
create unique index uk_projects_owner_name on projects (owner_id, lower(name));
create unique index uk_pr_comments_inline on pr_comments (repo_full_name, pr_number, fingerprint)
    where kind = 'inline';
create unique index uk_pr_comments_summary on pr_comments (repo_full_name, pr_number)
    where kind = 'summary';

-- History, worker queues, retention and foreign-key lookups.
create index ix_projects_owner_last_analysis on projects (owner_id, last_analysis_at desc);
create index ix_analyses_project_created on analyses (project_id, created_at desc);
create index ix_analyses_owner on analyses (owner_id);
create index ix_analyses_expires on analyses (expires_at);
create index ix_analyses_active_status on analyses (status) where status in ('queued', 'running');
create index ix_analyses_github_pr on analyses (repo_full_name, pr_number) where source = 'github';
create index ix_sessions_user on sessions (user_id);
create index ix_sessions_expires on sessions (expires_at);
create index ix_findings_analysis_severity on findings (analysis_id, severity_rank, id);
create index ix_findings_analysis_file on findings (analysis_id, file_id);
create index ix_findings_rule on findings (rule_id);
create index ix_findings_fingerprint on findings (fingerprint);
create index ix_feedback_author on feedback (author_id);
create index ix_fixes_finding on fixes (finding_id);
create index ix_fixes_requested_by on fixes (requested_by);
create index ix_suppressions_rule on suppressions (rule_id);
create index ix_suppressions_created_by on suppressions (created_by);
create index ix_llm_cache_rule on llm_cache (rule_id);
create index ix_llm_cache_expires on llm_cache (expires_at);
create index ix_webhook_deliveries_received on webhook_deliveries (received_at);
create index ix_pr_comments_analysis on pr_comments (last_analysis_id);

-- The database owns updated_at: inserts use DEFAULT now(), updates use this trigger.
create function set_updated_at()
returns trigger
language plpgsql
as $$
begin
    new.updated_at = now();
    return new;
end;
$$;

create trigger trg_projects_updated_at
    before update on projects for each row execute function set_updated_at();
create trigger trg_feedback_updated_at
    before update on feedback for each row execute function set_updated_at();
create trigger trg_pr_comments_updated_at
    before update on pr_comments for each row execute function set_updated_at();


