-- Путь и фрагмент нужны, чтобы показать подавление в настройках проекта, когда исходное замечание уже удалено
-- вместе со старым анализом (#114).
alter table suppressions
    add column file_path varchar(1024),
    add column snippet varchar(200);
create index ix_suppressions_project_created on suppressions (project_id, created_at desc);
