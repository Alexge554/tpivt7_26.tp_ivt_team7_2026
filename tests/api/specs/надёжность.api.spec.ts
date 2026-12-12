import { randomUUID } from 'node:crypto';
import { expect, test } from '../fixtures';
import { expectJsonObject } from '../support/проверки-ошибок';

const staticRules = ['REL-001', 'REL-003', 'REL-004', 'REL-005', 'REL-006', 'REL-007'];
const llmRule = 'REL-002';
const fixturePr = 54;

test('Каталог отдаёт шесть доступных статических правил надёжности и REL-002 (API-REL-01)', async ({
  api, sessions,
}) => {
  const { token } = await sessions.createActiveSession();
  const client = await api.withSession(token);
  const response = await client.get('/rules');
  expect(response.status).toBe(200);
  const body = expectJsonObject(response) as {
    items: { id: string; category: string; check_type: string; available: boolean }[];
  };
  const relevant = body.items.filter(rule => rule.category === 'Reliability');
  expect(relevant.map(rule => rule.id).sort()).toEqual([...staticRules, llmRule].sort());
  expect(relevant.filter(rule => rule.check_type === 'static' && rule.available).map(rule => rule.id).sort())
    .toEqual(staticRules);
  const config = await client.get('/config');
  expect(config.status).toBe(200);
  const llm = expectJsonObject(config).llm as { enabled: boolean };
  expect(llm.enabled).toEqual(expect.any(Boolean));
  expect(relevant.find(rule => rule.id === llmRule)).toMatchObject({ check_type: 'llm', available: llm.enabled });
});

test('Анализ PR учитывает сохранённую категорию, отчёт и JSON отражают результат (API-REL-02)', async ({
  api, sessions, dbPool,
}, testInfo) => {
  test.skip(process.env.RELIABILITY_GITHUB_FIXTURE !== '1', 'Нужен backend с GitHub-фикстурой из Wiki задачи #54.');
  const projectId = randomUUID();
  const { user, token } = await sessions.createActiveSession();
  const client = await api.withSession(token);
  const csrfHeaders = async () => {
    const { headerName, token } = await client.csrf();
    return { [headerName]: token };
  };
  const settingsPath = '/projects/' + projectId + '/check-settings';

  const { rows } = await dbPool.query<{ github_id: string }>('select github_id from users where id = $1', [user.id]);
  const repository = 'fixture/reliability-' + rows[0]!.github_id;
  await dbPool.query(
    'insert into projects (id, owner_id, name, repo_full_name) values ($1, $2, $3, $4)',
    [projectId, user.id, 'Reliability fixture', repository],
  );
  try {
    for (const enabled of [true, false]) {
      await test.step(enabled ? 'Надёжность включена' : 'Надёжность выключена', async () => {
        const saved = await client.put(settingsPath, {
          headers: await csrfHeaders(), data: { categories: enabled ? ['Security', 'Reliability'] : ['Security'] },
        });
        expect(saved.status).toBe(200);
        const reloaded = await client.get(settingsPath);
        expect(reloaded.status).toBe(200);
        expect(reloaded.data).toEqual(saved.data);
        const setup = expectJsonObject(reloaded) as {
          categories: { id: string; enabled: boolean; rules: { code: string; execution_available: boolean }[] }[];
          settings: { rules: Record<string, { enabled: boolean }> };
        };
        const category = setup.categories.find(item => item.id === 'Reliability');
        expect(category).toMatchObject({ enabled });
        expect(category?.rules.filter(rule => rule.execution_available).map(rule => rule.code).sort())
          .toEqual(staticRules);
        expect(category?.rules.find(rule => rule.code === llmRule))
          .toMatchObject({ available: false, execution_available: false, enabled: false });
        for (const id of staticRules) expect(setup.settings.rules[id]?.enabled ?? true).toBe(enabled);

        const launch = await client.post('/analyses', {
          headers: await csrfHeaders(), data: { project_id: projectId, pull_request_number: fixturePr, settings: setup.settings },
        });
        expect(launch.status, JSON.stringify(launch.data)).toBe(202);
        const id = expectJsonObject(launch).id;
        expect(id).toEqual(expect.any(String));
        const path = '/analyses/' + id;
        await expect.poll(async () => {
          const response = await client.get(path);
          return expectJsonObject(response).status;
        }, { timeout: 15_000 }).toBe('completed');
        const status = await client.get(path);
        expect(status.status).toBe(200);
        expect(status.data).toMatchObject({
          pull_request: { number: fixturePr },
          summary: {
            by_category: { Reliability: enabled ? staticRules.length : 0 },
            suppressed: { comment: enabled ? 1 : 0 },
            rules_not_run_llm: expect.arrayContaining([llmRule]),
          },
        });
        const summary = expectJsonObject(status).summary as { rules_disabled: string[] };
        expect(summary.rules_disabled.filter(rule => rule.startsWith('REL-')).sort())
          .toEqual(enabled ? [] : staticRules);

        const list = await client.get(path + '/findings?category=Reliability');
        expect(list.status).toBe(200);
        expect(list.data).toMatchObject({ total: enabled ? staticRules.length : 0 });
        const visible = (expectJsonObject(list).items as { rule_id: string; suppressed: boolean }[]);
        expect(visible.map(item => item.rule_id).sort()).toEqual(enabled ? staticRules : []);
        expect(visible.every(item => item.suppressed === false)).toBe(true);

        const download = await client.get(path + '/report.json');
        expect(download.status).toBe(200);
        expect(download.headers['content-disposition']).toMatch(/^attachment\b/);
        const report = expectJsonObject(download);
        expect(report).toMatchObject({ analysis: { id, status: 'completed' } });
        const findings = report.findings as { rule_id: string; line_start: number; suppressed: boolean }[];
        expect(findings).toHaveLength(enabled ? 7 : 0);
        if (enabled) {
          expect(findings.filter(item => item.rule_id === 'REL-006')).toEqual([
            expect.objectContaining({ file: 'tests/fixtures/reliability-pr/Example.java',
              line_start: 10, severity: 'MEDIUM', suppressed: false }),
          ]);
          expect(findings.filter(item => item.rule_id === 'REL-007')).toEqual(expect.arrayContaining([
            expect.objectContaining({ line_start: 11, suppressed: false }),
            expect.objectContaining({ line_start: 14, suppressed: true, suppression_reason: 'comment' }),
          ]));
        }
        await testInfo.attach(enabled ? 'reliability-enabled' : 'reliability-disabled', {
          body: JSON.stringify(report, null, 2), contentType: 'application/json',
        });
      });
    }
  } finally {
    await dbPool.query('delete from projects where id = $1', [projectId]);
  }
});
