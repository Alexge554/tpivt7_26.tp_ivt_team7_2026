import { randomUUID } from 'node:crypto';
import type { Page } from '@playwright/test';
import { config } from '../../shared/config';
import type { NewCheckPage, RuleCategory } from '../pages/new-check-page';
import type { ReportPage } from '../pages/report-page';
import { expect, test as base } from './index';

type TestPullRequest = { projectId: string; pr: string };

export function testForPullRequest(prefix: 'MNT' | 'PERF') {
  return base.extend<{ pullRequest: TestPullRequest }>({
    pullRequest: async ({ page, login, dbPool }, use) => {
      base.setTimeout(180_000);
      const link = process.env[`${prefix}_TEST_PR`];
      base.skip(!link, `Для прогона нужен URL открытого тестового PR в ${prefix}_TEST_PR`);
      const match = /^https:\/\/github\.com\/([\w.-]+\/[\w.-]+)\/pull\/(\d+)$/.exec(link ?? '');
      const githubId = Number(process.env[`${prefix}_TEST_GITHUB_ID`]);
      const githubLogin = process.env[`${prefix}_TEST_GITHUB_LOGIN`];
      if (!match?.[1] || !match[2] || !Number.isSafeInteger(githubId) || githubId <= 0 || !githubLogin) {
        throw new Error(`Укажите ${prefix}_TEST_PR, ${prefix}_TEST_GITHUB_ID и ${prefix}_TEST_GITHUB_LOGIN (владелец или участник репозитория)`);
      }

      const { user } = await login({ githubId, login: githubLogin });
      const csrf = await page.request.get(`${config.apiUrl}/auth/csrf`);
      await expect(csrf).toBeOK();
      const { token, header_name: header } = await csrf.json();
      const project = await page.request.post(`${config.apiUrl}/projects`, {
        headers: { [header]: token },
        data: { name: `${prefix} ${randomUUID()}`, repo_full_name: match[1] },
      });
      expect(project.status(), await project.text()).toBe(201);
      const { id } = await project.json();
      if (!id) throw new Error('API не вернул ID проекта');
      try {
        await use({ projectId: id, pr: match[2] });
      } finally {
        // Удаляем только проект этого теста. Его анализы удаляются каскадно.
        await dbPool.query('delete from projects where id = $1 and owner_id = $2', [id, user.id]);
      }
    },
  });
}

export function waitForApi(page: Page, path: string, method = 'GET') {
  return page.waitForResponse(response =>
    response.url() === `${config.apiUrl}${path}` && response.request().method() === method
  );
}

export async function saveCategory(
  newCheck: NewCheckPage, { projectId, pr }: TestPullRequest,
  id: RuleCategory, title: string, enabled: boolean,
) {
  const { page } = newCheck;
  const settingsPath = `/projects/${projectId}/check-settings`;
  const group = page.locator(`#categories-list [data-category="${id}"]`);
  const category = group.getByRole('checkbox', { name: title, exact: true });
  await page.goto('/');
  await newCheck.selectPullRequest(projectId, pr);
  await expect(category).toBeEnabled();
  await category.setChecked(enabled);
  const saved = waitForApi(page, settingsPath, 'PUT');
  await page.locator('#save-settings-btn').click();
  expect((await saved).status()).toBe(200);

  await page.reload();
  await newCheck.selectPullRequest(projectId, pr);
  const response = await page.request.get(`${config.apiUrl}${settingsPath}`);
  await expect(response).toBeOK();
  const { categories, settings } = await response.json() as { categories: { id: string }[]; settings: unknown };
  await expect(category).toBeChecked({ checked: enabled });
  await newCheck.openGroup(id);
  return { group, category: categories.find(item => item.id === id), settings };
}

export async function startAndWaitForReport(newCheck: NewCheckPage, report: ReportPage) {
  const { page } = newCheck;
  const launched = waitForApi(page, '/analyses', 'POST');
  await newCheck.start();
  const launch = await launched;
  expect(launch.status(), await launch.text()).toBe(202);
  const { id } = await launch.json();
  await expect(page).toHaveURL(new RegExp(`#/analyses/${id}$`), { timeout: 60_000 });
  await expect(report.exportJsonButton).toBeVisible({ timeout: 60_000 });
  await expect(report.exportJsonButton).toBeEnabled();
  return { id, request: launch.request() };
}
