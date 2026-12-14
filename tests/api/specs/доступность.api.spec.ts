import { randomUUID } from 'node:crypto';
import { expect, test } from '../fixtures';
import type { ApiClient } from '../clients/клиент-api';
import { expectJsonObject } from '../support/проверки-ошибок';

const staticRules = ['A11Y-001', 'A11Y-002', 'A11Y-003', 'A11Y-004', 'A11Y-005', 'A11Y-006'];
const severities: Record<string, string> = {
  'A11Y-001': 'MEDIUM',
  'A11Y-002': 'MEDIUM',
  'A11Y-003': 'MEDIUM',
  'A11Y-004': 'MEDIUM',
  'A11Y-005': 'LOW',
  'A11Y-006': 'LOW',
};
const fixturePr = 111;

type ExpectedFinding = {
  file: string;
  rule_id: string;
  severity: string;
  line_start: number;
  line_end: number;
  suppressed: boolean;
  suppression_reason: string | null;
};

function finding(
  file: string, ruleId: string, lineStart: number, lineEnd: number = lineStart,
  suppressed = false,
): ExpectedFinding {
  return {
    file: `src/a11y/${file}`,
    rule_id: ruleId,
    severity: severities[ruleId]!,
    line_start: lineStart,
    line_end: lineEnd,
    suppressed,
    suppression_reason: suppressed ? 'comment' : null,
  };
}

/**
 * Ожидания по примерам A11Y-001…A11Y-006 из требований #107 и граничным случаям.
 * Строки считаются по файлам tests/fixtures/a11y-pr; в PR они лежат в src/a11y,
 * потому что analyzer пропускает каталоги tests/fixtures и файлы *.spec.tsx.
 */
const expectedFindings: ExpectedFinding[] = [
  // A11yBoundaries.tsx
  finding('A11yBoundaries.tsx', 'A11Y-004', 6),
  finding('A11yBoundaries.tsx', 'A11Y-001', 30),
  finding('A11yBoundaries.tsx', 'A11Y-001', 38),
  finding('A11yBoundaries.tsx', 'A11Y-001', 39),
  finding('A11yBoundaries.tsx', 'A11Y-002', 45),
  finding('A11yBoundaries.tsx', 'A11Y-002', 49),
  finding('A11yBoundaries.tsx', 'A11Y-004', 56),
  finding('A11yBoundaries.tsx', 'A11Y-004', 57),
  finding('A11yBoundaries.tsx', 'A11Y-005', 66),
  finding('A11yBoundaries.tsx', 'A11Y-005', 68),
  finding('A11yBoundaries.tsx', 'A11Y-006', 79),
  finding('A11yBoundaries.tsx', 'A11Y-001', 88, 88, true),
  finding('A11yBoundaries.tsx', 'A11Y-001', 89, 89, true),
  finding('A11yBoundaries.tsx', 'A11Y-001', 91),
  finding('A11yBoundaries.tsx', 'A11Y-001', 98, 98, true),
  // A11yClick.tsx
  finding('A11yClick.tsx', 'A11Y-002', 2),
  finding('A11yClick.tsx', 'A11Y-002', 19),
  // A11yImage.tsx
  finding('A11yImage.tsx', 'A11Y-001', 2),
  finding('A11yImage.tsx', 'A11Y-001', 16, 19),
  finding('A11yImage.tsx', 'A11Y-001', 20),
  // A11yLabel.tsx
  finding('A11yLabel.tsx', 'A11Y-003', 2),
  finding('A11yLabel.tsx', 'A11Y-003', 28),
  // A11yLink.tsx
  finding('A11yLink.tsx', 'A11Y-005', 2),
  finding('A11yLink.tsx', 'A11Y-005', 6),
  // A11yName.tsx
  finding('A11yName.tsx', 'A11Y-004', 3),
  finding('A11yName.tsx', 'A11Y-004', 28),
  finding('A11yName.tsx', 'A11Y-001', 29),
  // A11yTabIndex.tsx
  finding('A11yTabIndex.tsx', 'A11Y-006', 4),
];

const visibleFindings = expectedFindings.filter(item => !item.suppressed).length;
const suppressedFindings = expectedFindings.length - visibleFindings;

type ReportFinding = {
  rule_id: string;
  category: string;
  severity: string;
  file: string;
  line_start: number;
  line_end: number;
  suppressed: boolean;
  suppression_reason?: string;
};

type SettingsBody = {
  categories: {
    id: string;
    title: string;
    enabled: boolean;
    rules: { code: string; enabled: boolean; available: boolean; execution_available: boolean }[];
  }[];
  settings: { rules: Record<string, { enabled: boolean }> };
};

async function csrfHeaders(client: ApiClient): Promise<Record<string, string>> {
  const { headerName, token } = await client.csrf();
  return { [headerName]: token };
}

async function launchAndWait(
  client: ApiClient, projectId: string, settings: { rules: Record<string, { enabled: boolean }> },
): Promise<{ id: string; summary: Record<string, unknown> }> {
  const launch = await client.post('/analyses', {
    headers: await csrfHeaders(client),
    data: { project_id: projectId, pull_request_number: fixturePr, settings },
  });
  expect(launch.status, JSON.stringify(launch.data)).toBe(202);
  const id = expectJsonObject(launch).id;
  expect(id).toEqual(expect.any(String));
  await expect.poll(async () => {
    const response = await client.get('/analyses/' + id);
    return expectJsonObject(response).status;
  }, { timeout: 30_000 }).toBe('completed');
  const status = await client.get('/analyses/' + id);
  expect(status.status).toBe(200);
  const summary = expectJsonObject(status).summary as Record<string, unknown>;
  return { id: id as string, summary };
}

async function accessibilitySettings(client: ApiClient, projectId: string): Promise<SettingsBody['settings']> {
  const saved = await client.put(`/projects/${projectId}/check-settings`, {
    headers: await csrfHeaders(client),
    data: { categories: ['Accessibility'] },
  });
  expect(saved.status, JSON.stringify(saved.data)).toBe(200);
  return (expectJsonObject(saved) as unknown as SettingsBody).settings;
}

test('Каталог отдаёт шесть статических правил доступности (API-A11Y-01)', async ({
  api, sessions,
}) => {
  const { token } = await sessions.createActiveSession();
  const client = await api.withSession(token);
  const response = await client.get('/rules');
  expect(response.status).toBe(200);
  const body = expectJsonObject(response) as {
    items: {
      id: string; category: string; check_type: string; default_severity: string;
      enabled_by_default: boolean; available: boolean; platforms: string[];
    }[];
  };
  const relevant = body.items.filter(rule => rule.category === 'Accessibility');
  expect(relevant.map(rule => rule.id).sort()).toEqual(staticRules);
  expect(relevant.every(rule => rule.check_type === 'static' && rule.available
    && rule.enabled_by_default && rule.platforms.includes('react'))).toBe(true);
  for (const rule of relevant) expect(rule.default_severity).toBe(severities[rule.id]);
});

test('Группа «Доступность» есть в настройках и сохраняется (API-A11Y-02)', async ({
  api, sessions, dbPool,
}) => {
  const projectId = randomUUID();
  const { user, token } = await sessions.createActiveSession();
  const client = await api.withSession(token);
  await dbPool.query(
    'insert into projects (id, owner_id, name, repo_full_name) values ($1, $2, $3, $4)',
    [projectId, user.id, 'Accessibility fixture', 'example/accessibility'],
  );
  try {
    const initial = await client.get(`/projects/${projectId}/check-settings`);
    expect(initial.status).toBe(200);
    const setup = expectJsonObject(initial) as unknown as SettingsBody;
    expect(setup.categories.map(category => category.id))
      .toEqual(['Security', 'Reliability', 'Performance', 'Maintainability', 'Accessibility']);
    const category = setup.categories.find(item => item.id === 'Accessibility');
    expect(category).toMatchObject({ id: 'Accessibility', title: 'Доступность', enabled: true });
    expect(category?.rules.map(rule => rule.code).sort()).toEqual(staticRules);
    expect(category?.rules.every(rule => rule.available && rule.execution_available && rule.enabled)).toBe(true);

    const saved = await client.put(`/projects/${projectId}/check-settings`, {
      headers: await csrfHeaders(client),
      data: { categories: ['Accessibility'] },
    });
    expect(saved.status).toBe(200);
    const reloaded = await client.get(`/projects/${projectId}/check-settings`);
    expect(reloaded.status).toBe(200);
    expect(reloaded.data).toEqual(saved.data);
    const after = expectJsonObject(reloaded) as unknown as SettingsBody;
    expect(after.categories.filter(item => item.enabled).map(item => item.id)).toEqual(['Accessibility']);
    const selected = after.categories.find(item => item.id === 'Accessibility');
    expect(selected?.rules).toHaveLength(staticRules.length);
    expect(selected?.rules.every(rule => rule.enabled && rule.execution_available)).toBe(true);
    for (const id of staticRules) expect(after.settings.rules[id]).toBeUndefined();
  } finally {
    await dbPool.query('delete from projects where id = $1 and owner_id = $2', [projectId, user.id]);
  }
});

test('Анализ PR находит все примеры A11Y, подавления и не трогает тестовые файлы (API-A11Y-03)', async ({
  api, sessions, dbPool,
}, testInfo) => {
  test.skip(process.env.A11Y_GITHUB_FIXTURE !== '1',
    'Нужен backend с локальной заглушкой GitHub (tests/scripts/reliability-github-fixture.mjs) и A11Y_GITHUB_FIXTURE=1');
  test.setTimeout(120_000);
  const projectId = randomUUID();
  const { user, token } = await sessions.createActiveSession();
  const client = await api.withSession(token);
  const { rows } = await dbPool.query<{ github_id: string }>(
    'select github_id from users where id = $1', [user.id],
  );
  await dbPool.query(
    'insert into projects (id, owner_id, name, repo_full_name) values ($1, $2, $3, $4)',
    [projectId, user.id, 'Accessibility fixture', 'fixture/accessibility-' + rows[0]!.github_id],
  );
  try {
    const settings = await accessibilitySettings(client, projectId);
    const { id, summary } = await launchAndWait(client, projectId, settings);

    const download = await client.get(`/analyses/${id}/report.json`);
    expect(download.status).toBe(200);
    expect(download.headers['content-disposition']).toMatch(/^attachment\b/);
    const report = expectJsonObject(download);
    expect(report).toMatchObject({ analysis: { id, status: 'completed' } });
    const findings = (report.findings as ReportFinding[])
      .filter(item => item.category === 'Accessibility')
      .map(item => ({
        file: item.file,
        rule_id: item.rule_id,
        severity: item.severity,
        line_start: item.line_start,
        line_end: item.line_end,
        suppressed: item.suppressed,
        suppression_reason: item.suppression_reason ?? null,
      }))
      .sort((a, b) => a.file.localeCompare(b.file)
        || a.line_start - b.line_start || a.rule_id.localeCompare(b.rule_id));
    expect(summary.by_category).toMatchObject({ Accessibility: visibleFindings });
    expect(summary.suppressed).toMatchObject({ comment: suppressedFindings });
    const disabled = summary.rules_disabled as string[];
    expect(disabled.filter(rule => rule.startsWith('A11Y-'))).toEqual([]);
    const list = await client.get(`/analyses/${id}/findings?category=Accessibility`);
    expect(list.status).toBe(200);
    expect(expectJsonObject(list).total).toBe(visibleFindings);
    expect(findings).toEqual(expectedFindings);
    for (const item of report.findings as ReportFinding[]) {
      expect(item.file).not.toMatch(/(^|\/)(__tests__|test|tests|fixtures)(\/|$)|\.(spec|test|stories)\.tsx$/);
    }
    await testInfo.attach('a11y-report.json', {
      body: JSON.stringify(report, null, 2), contentType: 'application/json',
    });
  } finally {
    await dbPool.query('delete from projects where id = $1 and owner_id = $2', [projectId, user.id]);
  }
});

test('Тот же PR с выключенной группой «Доступность» не даёт замечаний A11Y (API-A11Y-04)', async ({
  api, sessions, dbPool,
}) => {
  test.skip(process.env.A11Y_GITHUB_FIXTURE !== '1',
    'Нужен backend с локальной заглушкой GitHub и A11Y_GITHUB_FIXTURE=1');
  test.setTimeout(120_000);
  const projectId = randomUUID();
  const { user, token } = await sessions.createActiveSession();
  const client = await api.withSession(token);
  const { rows } = await dbPool.query<{ github_id: string }>(
    'select github_id from users where id = $1', [user.id],
  );
  await dbPool.query(
    'insert into projects (id, owner_id, name, repo_full_name) values ($1, $2, $3, $4)',
    [projectId, user.id, 'Accessibility fixture', 'fixture/accessibility-' + rows[0]!.github_id],
  );
  try {
    const saved = await client.put(`/projects/${projectId}/check-settings`, {
      headers: await csrfHeaders(client),
      data: { categories: ['Security'] },
    });
    expect(saved.status).toBe(200);
    const settings = (expectJsonObject(saved) as unknown as SettingsBody).settings;
    const { id, summary } = await launchAndWait(client, projectId, settings);
    expect(summary.by_category).toMatchObject({ Accessibility: 0 });
    const disabled = summary.rules_disabled as string[];
    expect(disabled.filter(rule => rule.startsWith('A11Y-')).sort()).toEqual(staticRules);

    const list = await client.get(`/analyses/${id}/findings?category=Accessibility`);
    expect(list.status).toBe(200);
    expect(expectJsonObject(list).total).toBe(0);
    const download = await client.get(`/analyses/${id}/report.json`);
    expect(download.status).toBe(200);
    const findings = (expectJsonObject(download).findings as ReportFinding[])
      .filter(item => item.category === 'Accessibility');
    expect(findings).toEqual([]);
  } finally {
    await dbPool.query('delete from projects where id = $1 and owner_id = $2', [projectId, user.id]);
  }
});

test('Выключение одного правила A11Y-003 исключает только его замечания (API-A11Y-05)', async ({
  api, sessions, dbPool,
}) => {
  test.skip(process.env.A11Y_GITHUB_FIXTURE !== '1',
    'Нужен backend с локальной заглушкой GitHub и A11Y_GITHUB_FIXTURE=1');
  test.setTimeout(120_000);
  const projectId = randomUUID();
  const { user, token } = await sessions.createActiveSession();
  const client = await api.withSession(token);
  const { rows } = await dbPool.query<{ github_id: string }>(
    'select github_id from users where id = $1', [user.id],
  );
  await dbPool.query(
    'insert into projects (id, owner_id, name, repo_full_name) values ($1, $2, $3, $4)',
    [projectId, user.id, 'Accessibility fixture', 'fixture/accessibility-' + rows[0]!.github_id],
  );
  try {
    const base = await accessibilitySettings(client, projectId);
    const settings = {
      ...base,
      rules: { ...base.rules, 'A11Y-003': { enabled: false } },
    };
    const { id, summary } = await launchAndWait(client, projectId, settings);
    const withoutA11y003 = expectedFindings.filter(item => item.rule_id !== 'A11Y-003');
    const visible = withoutA11y003.filter(item => !item.suppressed).length;
    expect(summary.by_category).toMatchObject({ Accessibility: visible });
    expect((summary.rules_disabled as string[]).filter(rule => rule.startsWith('A11Y-')))
      .toEqual(['A11Y-003']);
    const download = await client.get(`/analyses/${id}/report.json`);
    expect(download.status).toBe(200);
    const findings = (expectJsonObject(download).findings as ReportFinding[])
      .filter(item => item.category === 'Accessibility');
    expect(findings).toHaveLength(withoutA11y003.length);
    expect(findings.some(item => item.rule_id === 'A11Y-003')).toBe(false);
  } finally {
    await dbPool.query('delete from projects where id = $1 and owner_id = $2', [projectId, user.id]);
  }
});
