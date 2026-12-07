alter table findings
    add column complexity integer check (complexity > 0),
    add column column_start integer not null default 0 check (column_start >= 0),
    drop constraint uk_findings_analysis_rule_file_line,
    add constraint uk_findings_analysis_rule_file_line unique (analysis_id, rule_id, file_id, line_start, column_start);
