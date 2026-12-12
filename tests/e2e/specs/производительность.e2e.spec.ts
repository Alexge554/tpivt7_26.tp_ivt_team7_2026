import { expect } from '../fixtures';
import { saveCategory, startAndWaitForReport, testForPullRequest, waitForApi } from '../fixtures/pull-request';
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
const test = testForPullRequest('PERF');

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
  pullRequest, newCheck, report,
}) => {
  const { pr } = pullRequest;
  for (const enabled of [true, false]) {
    await test.step(enabled ? 'Производительность включена' : 'Производительность выключена', async () => {
      const { group, category } = await saveCategory(
        newCheck, pullRequest, 'Performance', 'Производительность', enabled,
      );
      expect(category).toMatchObject({
        enabled,
        rules: ids.map(code => ({ code, enabled, available: true, execution_available: true })),
      });
      for (const id of ids) {
        const rule = group.getByRole('checkbox', { name: new RegExp(id) });
        await expect(rule).toBeEnabled();
        await expect(rule).toBeChecked({ checked: enabled });
      }

      const { id } = await startAndWaitForReport(newCheck, report);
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
});
