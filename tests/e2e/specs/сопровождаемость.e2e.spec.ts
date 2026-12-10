import { randomUUID } from 'node:crypto';
import type { Page } from '@playwright/test';
import { config } from '../../shared/config';
import { expect, test } from '../fixtures';

const file = 'qa/maintainability/ComplexityExample.java';
const api = config.apiUrl;

function waitForApi(page: Page, path: string, method = 'GET') {
  return page.waitForResponse(response =>
    response.url() === `${api}${path}` && response.request().method() === method
  );
}

test('TC-MNT-07–09: настройки, отчёт и JSON при двух проверках одного PR', async ({
  page, login, newCheck, report, detail, dbPool,
}) => {
  test.setTimeout(180_000);
  const link = process.env.MNT_TEST_PR;
  test.skip(!link, 'Для прогона нужен URL открытого тестового PR в MNT_TEST_PR');
  const fixture = /^https:\/\/github\.com\/([\w.-]+\/[\w.-]+)\/pull\/(\d+)$/.exec(link ?? '');
  const githubId = Number(process.env.MNT_TEST_GITHUB_ID);
  const githubLogin = process.env.MNT_TEST_GITHUB_LOGIN;
  if (!fixture?.[1] || !fixture[2] || !Number.isSafeInteger(githubId) || githubId <= 0 || !githubLogin) {
    throw new Error('Укажите MNT_TEST_PR, MNT_TEST_GITHUB_ID и MNT_TEST_GITHUB_LOGIN (владелец или участник репозитория)');
  }
  const repo = fixture[1];
  const pr = fixture[2];
  const { user } = await login({ githubId, login: githubLogin });
  const analysisIds: string[] = [];
  let projectId: string | undefined;
  try {
    const csrf = await page.request.get(`${api}/auth/csrf`);
    await expect(csrf).toBeOK();
    const { token, header_name: header } = await csrf.json();
    const project = await page.request.post(`${api}/projects`, {
      headers: { [header]: token },
      data: { name: `MNT ${randomUUID()}`, repo_full_name: repo },
    });
    expect(project.status(), await project.text()).toBe(201);
    projectId = (await project.json()).id;
    if (!projectId) throw new Error('API не вернул ID проекта');
    const savedProjectId = projectId;
    const settingsPath = `/projects/${projectId}/check-settings`;
    const group = page.locator('#categories-list [data-category="Maintainability"]');
    const category = group.getByRole('checkbox', { name: 'Сопровождаемость', exact: true });

    for (const enabled of [true, false]) {
      await test.step(enabled ? 'Сопровождаемость включена' : 'Сопровождаемость выключена', async () => {
        await page.goto('/');
        await newCheck.selectPullRequest(savedProjectId, pr);
        await expect(category).toBeEnabled();
        await category.setChecked(enabled);
        const saved = waitForApi(page, settingsPath, 'PUT');
        await page.locator('#save-settings-btn').click();
        expect((await saved).status()).toBe(200);

        await page.reload();
        await newCheck.selectPullRequest(savedProjectId, pr);
        const settings = await page.request.get(`${api}${settingsPath}`);
        await expect(settings).toBeOK();
        const { categories, settings: savedSettings } = await settings.json() as { categories: { id: string }[]; settings: unknown };
        expect(categories.find(item => item.id === 'Maintainability')).toMatchObject({
          enabled,
          rules: [{ code: 'MNT-001', enabled, available: true, execution_available: true }],
        });
        await expect(category).toBeChecked({ checked: enabled });
        await newCheck.openGroup('Maintainability');
        const item = group.locator('.rule-item').filter({ hasText: 'MNT-001' });
        await expect(item.getByRole('checkbox')).toBeEnabled();
        await expect(item.getByRole('checkbox')).toBeChecked({ checked: enabled });
        if (enabled) {
          const opened = page.context().waitForEvent('page');
          await item.locator('.text-btn').click();
          const tab = await opened;
          try {
            await expect(tab).toHaveURL(/#\/rules\/MNT-001$/);
            await expect(tab.locator('.rule-title-id')).toHaveText('MNT-001');
            await expect(tab.locator('#view-rule-detail')).toContainText('MEDIUM от 16');
          } finally {
            await tab.close();
          }
        }

        const launched = waitForApi(page, '/analyses', 'POST');
        await newCheck.start();
        const launch = await launched;
        expect(launch.status(), await launch.text()).toBe(202);
        expect(launch.request().postDataJSON().settings).toEqual(savedSettings);
        const { id } = await launch.json();
        analysisIds.push(id);
        await expect(page).toHaveURL(new RegExp(`#/analyses/${id}$`), { timeout: 60_000 });
        await expect(report.exportJsonButton).toBeVisible({ timeout: 60_000 });
        await expect(report.exportJsonButton).toBeEnabled();
        const allRows = report.row('MNT-001');
        const row = allRows.filter({ has: page.locator(`.report-file[title="${file}"]`) });
        await expect(row).toHaveCount(enabled ? 1 : 0);
        const { body } = await report.downloadJson();
        const { analysis, findings } = body as {
          analysis: {
            id: string; status: string; pull_request: { number: number };
            summary: {
              findings_total: number; by_category: Record<string, number>;
              by_severity: Record<string, number>; rules_disabled: string[]; rules_not_implemented: string[];
            };
          };
          findings: { rule_id: string; category: string; severity: string; file: string; message: string; recommendation: string }[];
        };
        expect(analysis).toMatchObject({ id, status: 'completed', pull_request: { number: Number(pr) } });
        const maintainability = findings.filter(finding => finding.category === 'Maintainability');
        const fixtureFindings = maintainability.filter(finding => finding.file === file);
        expect(fixtureFindings).toHaveLength(enabled ? 1 : 0);
        if (!enabled) {
          expect(maintainability).toHaveLength(0);
          await expect(allRows).toHaveCount(0);
        }
        expect(analysis.summary.by_category.Maintainability ?? 0).toBe(maintainability.length);
        expect(analysis.summary.findings_total).toBe(findings.length);
        expect(analysis.summary.by_severity.LOW ?? 0).toBe(findings.filter(f => f.severity === 'LOW').length);
        await expect(report.stat('total')).toHaveText(String(analysis.summary.findings_total));
        await expect(report.stat('low')).toHaveText(String(analysis.summary.by_severity.LOW ?? 0));
        await expect(page.getByText(`Сопровождаемость: ${maintainability.length}`, { exact: true })).toBeVisible();
        expect(analysis.summary.rules_not_implemented).not.toContain('MNT-001');

        if (enabled) {
          expect(analysis.summary.rules_disabled).not.toContain('MNT-001');
          const finding = fixtureFindings[0];
          if (!finding) throw new Error('В JSON отсутствует замечание MNT-001');
          expect(finding).toMatchObject({
            rule_id: 'MNT-001', severity: 'LOW', file, line_start: 2, line_end: 15,
            suppressed: false, suggested_fix: null,
            message: 'Цикломатическая сложность метода `score`: 11 (порог 10). Ветвления: if 10.',
            recommendation: expect.stringContaining('Используйте ранние возвраты'),
          });
          await expect(row).toContainText('LOW');
          await expect(row.locator('.report-file')).toHaveAttribute('title', file);
          await expect(row.locator('.report-file')).toContainText('ComplexityExample.java:2');
          await row.click();
          await expect(detail.howFix).toHaveText(finding.recommendation);
          await expect(detail.whatWrong).toHaveText(finding.message);
          await expect(detail.badges).toContainText('Сопровождаемость');
        } else {
          expect(analysis.summary.rules_disabled).toContain('MNT-001');
          await expect(report.warningBanner).toContainText('MNT-001');
        }
        await test.info().attach(enabled ? 'MNT-001 enabled' : 'MNT-001 disabled', {
          body: JSON.stringify(body, null, 2), contentType: 'application/json',
        });
        await test.info().attach(enabled ? 'Отчёт с MNT-001' : 'Отчёт без MNT-001', {
          body: await page.screenshot(), contentType: 'image/png',
        });
      });
    }
  } finally {
    for (const id of analysisIds) {
      await dbPool.query('delete from analyses where id = $1 and owner_id = $2', [id, user.id]);
    }
    if (projectId) await dbPool.query('delete from projects where id = $1 and owner_id = $2', [projectId, user.id]);
  }
});
