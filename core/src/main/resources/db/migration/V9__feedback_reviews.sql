-- Решения команды по отметкам пользователей: очередь разбора на странице «Качество правил» (#121).
-- Отметка без строки здесь — новая. Решение удаляется вместе с отметкой.
create table feedback_reviews (
    feedback_id uuid not null,
    status varchar(12) not null check (status in ('rule_bug','message','requirements','user_wrong','duplicate')),
    issue_url varchar(300) check (issue_url ~ '^https://github\.com/[^[:space:]]+$'),
    reviewer_id uuid,
    reviewed_at timestamptz not null default now(),
    primary key (feedback_id),
    constraint fk_feedback_reviews_feedback foreign key (feedback_id) references feedback (id) on delete cascade,
    constraint fk_feedback_reviews_reviewer foreign key (reviewer_id) references users (id) on delete set null
);
create index ix_findings_created_rule on findings (created_at, rule_id);
