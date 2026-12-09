import { randomUUID } from 'node:crypto';
import type { Page } from '@playwright/test';
import { config } from '../../shared/config';
import { expect, test } from '../fixtures';
import { RulesPage } from '../pages/rules-page';

const java = 'qa/performance/PerformanceExample.java';
const angular = 'qa/performance/angular/users.component.ts';
const cases = [
  ['PERF-001', 'Запрос к базе данных внутри цикла', ['java', 'ts_backend'], 'MEDIUM', java, 16, 'findAllById'],
  ['PERF-002', 'Блокирующий вызов в асинхронном контексте', ['java', 'ts_backend'], 'MEDIUM', java, 28, 'flatMap'],
  ['PERF-003', 'Вложенный subscribe в RxJS', ['angular'], 'MEDIUM', angular, 9, 'switchMap'],
  ['PERF-004', 'Линейный поиск по коллекции внутри цикла', ['java', 'ts_backend', 'react', 'angular'], 'MEDIUM', java, 41, 'Set'],
  ['PERF-005', 'Повторное дорогое вычисление внутри цикла', ['java', 'ts_backend', 'react', 'angular'], 'LOW', java, 58, 'цикл'],
  ['PERF-006', 'Конкатенация строк в цикле', ['java'], 'LOW', java, 75, 'StringBuilder'],
] as const;
const ids = cases.map(([id]) => id);
const api = config.apiUrl;

function waitForApi(page: Page, path: string, method = 'GET') {
  return page.waitForResponse(response =>
    response.url() === `${api}${path}` && response.request().method() === method
  );
}

test('E2E-PERF-01: шесть правил доступны в каталоге и имеют заполненные карточки', async ({
  login, page,
}) => {
  await login();
  const catalogResponse = waitForApi(page, '/rules');
  await page.goto('/#/rules');
  const response = await catalogResponse;
  expect(response.status()).toBe(200);
  const { items } = await response.json() as { items: { id: string; category: string }[] };
  expect(items.filter(rule => rule.category === 'Performance').map(rule => rule.id).sort()).toEqual(ids);

  const rules = new RulesPage(page);
  await rules.filter('category', 'Performance');
  await expect(rules.rows).toHaveCount(cases.length);
  for (const [id, title, platforms, severity, , , recommendation] of cases) {
    await test.step(id, async () => {
      expect(items.find(rule => rule.id === id)).toMatchObject({
        title, check_type: 'static', available: true, default_severity: severity,
        platforms: expect.arrayContaining([...platforms]),
      });
      const catalogRow = rules.rows.filter({ has: page.getByRole('link', { name: title, exact: true }) });
      await expect(catalogRow.getByText('Выполняется', { exact: true })).toBeVisible();
      await rules.openRule(id);
      await expect(rules.detail.locator('.rule-title')).toContainText(title);
      for (const heading of ['Что проверяем', 'Условия срабатывания', 'Когда не срабатывает']) {
        const section = rules.detail.locator('section.rule-card').filter({
          has: page.getByRole('heading', { name: heading, exact: true }),
        });
        await expect(section.locator('p, li').first()).not.toBeEmpty();
      }
      await expect(rules.detail.locator('.example-box.bad code').first()).not.toBeEmpty();
      await expect(rules.detail.locator('.example-box.good code').first()).not.toBeEmpty();
      await expect(rules.detail.locator('.rule-recommendation-card')).toContainText(recommendation);
      await rules.back();
    });
  }
});

test('E2E-PERF-02: сохранённая категория влияет на отчёт и JSON одного PR', async ({
  page, login, newCheck, report, dbPool,
}) => {
  test.setTimeout(180_000);
  const link = process.env.PERF_TEST_PR;
  test.skip(!link, 'Для прогона нужен URL открытого тестового PR в PERF_TEST_PR');
  const fixture = /^https:\/\/github\.com\/([\w.-]+\/[\w.-]+)\/pull\/(\d+)$/.exec(link ?? '');
  const githubId = Number(process.env.PERF_TEST_GITHUB_ID);
  const githubLogin = process.env.PERF_TEST_GITHUB_LOGIN;
  if (!fixture || !Number.isSafeInteger(githubId) || githubId <= 0 || !githubLogin) {
    throw new Error('Укажите PERF_TEST_PR, PERF_TEST_GITHUB_ID и PERF_TEST_GITHUB_LOGIN (владелец или участник репозитория)');
  }
  const [, repo, pr] = fixture;
  const { user } = await login({ githubId, login: githubLogin });
  try {
    const csrf = await page.request.get(`${api}/auth/csrf`);
    await expect(csrf).toBeOK();
    const { token, header_name: header } = await csrf.json();
    const project = await page.request.post(`${api}/projects`, {
      headers: { [header]: token },
      data: { name: `PERF ${randomUUID()}`, repo_full_name: repo },
    });
    expect(project.status(), await project.text()).toBe(201);
    const { id: projectId } = await project.json();
    const settingsPath = `/projects/${projectId}/check-settings`;
    const group = page.locator('#categories-list [data-category="Performance"]');
    const category = group.getByRole('checkbox', { name: 'Производительность', exact: true });

    for (const enabled of [true, false]) {
      await test.step(enabled ? 'Производительность включена' : 'Производительность выключена', async () => {
        await page.goto('/');
        await newCheck.selectPullRequest(projectId, pr!);
        await expect(category).toBeEnabled();
        await category.setChecked(enabled);
        const saved = waitForApi(page, settingsPath, 'PUT');
        await page.locator('#save-settings-btn').click();
        expect((await saved).status()).toBe(200);

        await page.reload();
        await newCheck.selectPullRequest(projectId, pr!);
        const settings = await page.request.get(`${api}${settingsPath}`);
        await expect(settings).toBeOK();
        const { categories } = await settings.json() as { categories: { id: string }[] };
        expect(categories.find(item => item.id === 'Performance')).toMatchObject({
          enabled,
          rules: ids.map(code => ({ code, enabled, available: true, execution_available: true })),
        });
        await expect(category).toBeChecked({ checked: enabled });
        await newCheck.openGroup('Performance');
        for (const id of ids) {
          const rule = group.getByRole('checkbox', { name: new RegExp(id) });
          await expect(rule).toBeEnabled();
          await expect(rule).toBeChecked({ checked: enabled });
        }

        const launched = waitForApi(page, '/analyses', 'POST');
        await newCheck.start();
        const launch = await launched;
        expect(launch.status(), await launch.text()).toBe(202);
        const { id } = await launch.json();
        await expect(page).toHaveURL(new RegExp(`#/analyses/${id}$`), { timeout: 60_000 });
        await expect(report.exportJsonButton).toBeVisible({ timeout: 60_000 });
        await expect(report.exportJsonButton).toBeEnabled();
        for (const [ruleId, , , severity, file, line] of cases) {
          const row = report.row(ruleId);
          await expect(row).toHaveCount(enabled ? 1 : 0);
          if (enabled) {
            await expect(row).toContainText(severity);
            const location = row.locator('.report-file');
            await expect(location).toHaveAttribute('title', file);
            await expect(location).toContainText(`${file.split('/').pop()}:${line}`);
          }
        }
        const { body } = await report.downloadJson();
        expect(body).toMatchObject({
          analysis: { id, status: 'completed', pull_request: { number: Number(pr) } },
        });
        const { analysis, findings } = body as {
          analysis: { summary: { by_category: Record<string, number>; rules_disabled: string[] } };
          findings: { rule_id: string; category: string }[];
        };
        const performance = findings.filter(finding => finding.category === 'Performance');
        expect(performance).toHaveLength(enabled ? cases.length : 0);
        if (enabled) {
          expect(performance).toEqual(expect.arrayContaining(cases.map(([rule_id, , , severity, file, line]) =>
            expect.objectContaining({
              rule_id, severity, file, line_start: line, line_end: line, suppressed: false,
              message: expect.stringMatching(/\S/), recommendation: expect.stringMatching(/\S/),
            })
          )));
        }
        expect(analysis.summary.by_category?.Performance ?? 0).toBe(enabled ? cases.length : 0);
        expect(analysis.summary.rules_disabled.filter(rule => rule.startsWith('PERF-')).sort())
          .toEqual(enabled ? [] : ids);
      });
    }
  } finally {
    await dbPool.query('delete from analyses where owner_id = $1', [user.id]);
    await dbPool.query('delete from projects where owner_id = $1', [user.id]);
  }
});
