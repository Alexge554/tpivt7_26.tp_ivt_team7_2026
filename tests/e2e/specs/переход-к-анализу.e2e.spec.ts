import { expect, Page, test } from '@playwright/test';
import { Header } from '../pages/header';
import { NewCheckPage } from '../pages/new-check-page';

const project = { id: '12345678-1234-1234-1234-123456789abc', name: 'Shop', repo_full_name: 'acme/shop' };
const emptyProject = { id: '12345678-1234-1234-1234-123456789abd', name: 'Empty', repo_full_name: 'acme/empty' };
const analysisId = 'abcdefab-1234-1234-1234-123456789abc';
const analysisHref = '#/analyses/' + analysisId;
const createdAt = '2026-10-22T08:40:00Z';
const pullRequest = {
  number: 128, title: 'Оплата заказа', repo: project.repo_full_name, state: 'open', updated_at: createdAt,
};
const projectPath = '/api/v1/projects/' + project.id;
const analysesPath = '/api/v1/analyses';
const analysisPath = analysesPath + '/' + analysisId;

async function mockApi(page: Page, status: 'running' | 'completed', saved: boolean): Promise<void> {
  const analysis = {
    id: analysisId, project_id: project.id, project, pull_request: pullRequest, status, created_at: createdAt,
    progress: { stage: 'rules', files_total: 2, files_done: 1 }, summary: { findings_total: 0 }, is_owner: true,
  };
  const responses = new Map<string, unknown>([
    ['/api/v1/me', { user: { login: 'ivanov' } }],
    ['/api/v1/auth/csrf', { token: 'test-token' }],
    ['/api/v1/projects', { items: [
      { ...project, last_analysis_id: saved ? analysisId : null, last_analysis_at: saved ? createdAt : null },
      { ...emptyProject, last_analysis_id: null },
    ] }],
    [projectPath + '/pull-requests', { items: [pullRequest] }],
    [projectPath + '/pull-requests/128/files', {
      ...pullRequest,
      totals: { changed: 1, to_check: 1 },
      files: [{ path: 'Order.java', change: 'modified', additions: 2, deletions: 0, platform: 'java', skip_reason: null }],
    }],
    [projectPath + '/check-settings', {
      categories: [{ id: 'Security', title: 'Безопасность', rules: [{ code: 'SEC-001', title: 'Правило', enabled: true }] }],
    }],
    ['/api/v1/projects/' + emptyProject.id + '/pull-requests', { items: [] }],
    ['/api/v1/rules', { items: [] }],
    [analysisPath, analysis],
    [analysisPath + '/findings', { items: [], total: 0, page: 1, page_size: 50 }],
  ]);

  await page.addInitScript(() => {
    Object.assign(window, { AUTOREVIEW_API_BASE_URL: window.location.origin });
  });
  await page.route('**/api/v1/**', async route => {
    const request = route.request();
    const path = new URL(request.url()).pathname;

    if (path === analysesPath && request.method() === 'POST') {
      expect(request.postDataJSON()).toMatchObject({ project_id: project.id, pull_request_number: 128 });
      await route.fulfill({ status: 202, json: { ...analysis, status: 'queued' } });
      return;
    }

    const response = responses.get(path);
    if (response === undefined) {
      await route.fulfill({ status: 404 });
      return;
    }
    await route.fulfill({ json: response });
  });
}

test.describe('E2E: переход к анализу из меню проектов', () => {
  test('E2E-PROJECT-NAV-01: после новой проверки меню возвращает к только что запущенному анализу', async ({ page }) => {
    await mockApi(page, 'running', false);
    const newCheck = new NewCheckPage(page);
    const header = new Header(page);

    await page.goto('/');
    await expect(newCheck.startCheckButton).toBeEnabled();
    await newCheck.startCheckButton.click();
    await expect(page.locator('#analysis-status-title')).toHaveText('Идёт анализ');
    await header.navNewCheck.click();
    await expect(page.locator('#view-new-check')).toBeVisible();

    await page.locator('#projects-dropdown-btn').click();
    await page.locator('#header-projects-list').getByRole('link', { name: /^Shop/ }).click();
    await expect(page).toHaveURL(new RegExp('/' + analysisHref + '$'));
    await expect(page.locator('#analysis-status-title')).toHaveText('Идёт анализ');
  });

  test('E2E-PROJECT-NAV-02: сохранённый отчёт открывается из мобильного меню', async ({ page }) => {
    await mockApi(page, 'completed', true);
    await page.setViewportSize({ width: 390, height: 844 });
    await page.goto('/');

    await page.locator('#mobile-menu-btn').click();
    await page.locator('#mob-projects-list').getByRole('link', { name: /^Shop/ }).click();

    await expect(page).toHaveURL(new RegExp('/' + analysisHref + '$'));
    await expect(page.locator('#view-report')).toBeVisible();
    await expect(page.locator('#report-meta-info')).toContainText('Проект Shop · Pull Request #128');
    await expect(page.locator('#mobile-drawer')).toBeHidden();
  });

  test('E2E-PROJECT-NAV-03: для проекта без анализа открывается новая проверка', async ({ page }) => {
    await mockApi(page, 'running', false);
    await page.goto('/');

    await page.locator('#projects-dropdown-btn').click();
    await page.locator('#header-projects-list').getByRole('link', { name: /^Empty/ }).click();

    await expect(page.locator('#view-new-check')).toBeVisible();
    await expect(new NewCheckPage(page).projectSelect).toHaveValue(emptyProject.id);
  });
});
