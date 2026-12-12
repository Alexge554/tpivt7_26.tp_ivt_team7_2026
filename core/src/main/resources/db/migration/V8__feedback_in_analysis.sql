-- Причина подавления, повторно найденные замечания и результат проверки отметки «Исправлено» (#115).
alter table findings
    add column suppression_reason varchar(8) check (suppression_reason in ('comment','feedback')),
    add column found_again boolean not null default false;
update findings set suppression_reason = 'comment' where suppressed;
alter table findings
    add constraint ck_findings_suppression_reason check (suppressed = (suppression_reason is not null));

alter table feedback
    add column fix_status varchar(11) check (fix_status in ('confirmed','found_again')),
    add column fix_checked_at timestamptz,
    add column fix_checked_analysis_id uuid,
    add constraint fk_feedback_fix_checked_analysis foreign key (fix_checked_analysis_id)
        references analyses (id) on delete set null,
    add constraint ck_feedback_fix_status check (fix_status is null or type = 'fixed'),
    add constraint ck_feedback_fix_checked check ((fix_status is null) = (fix_checked_at is null));
create index ix_feedback_unchecked_fixed on feedback (finding_id) where type = 'fixed' and fix_status is null;
