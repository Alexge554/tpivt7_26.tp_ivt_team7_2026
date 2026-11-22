import { expect, test } from '@playwright/test';
import { NewCheckPage } from '../pages/new-check-page';

const projectId = '12345678-1234-1234-1234-123456789abc';
const projectPath = `/api/v1/projects/${projectId}`;
const pullRequest = {
  number: 128,
  repo: 'acme/shop-backend',
  title: 'Оплата заказа картой',
  state: 'open',
  head_ref: 'feature/card-payment',
  base_ref: 'main',
  author: 'ivanov',
  updated_at: '2026-10-22T08:40:00Z',
};

const responses = new Map<string, unknown>([
  ['/api/v1/me', { user: { login: 'ivanov' } }],
  ['/api/v1/auth/csrf', { token: 'test-token' }],
  ['/api/v1/projects', { items: [{ id: projectId, name: 'Shop', repo_full_name: pullRequest.repo }] }],
  [`${projectPath}/pull-requests`, { items: [pullRequest] }],
  [`${projectPath}/pull-requests/128/files`, {
    ...pullRequest,
    totals: { changed: 2, to_check: 1 },
    files: [
      { path: 'OrderService.java', change: 'modified', additions: 2, deletions: 1, platform: 'java', skip_reason: null },
      { path: 'generated.ts', change: 'modified', additions: 500, deletions: 0, skip_reason: 'file_too_large' },
    ],
  }],
  [`${projectPath}/check-settings`, {
    categories: [{ id: 'Security', title: 'Безопасность', rules: [{ code: 'SEC-001', title: 'Правило', enabled: true }] }],
  }],
  ['/api/v1/rules', { items: [] }],
]);

// Проверяем связывание списка проектов, PR и предпросмотра через HTTP.
// Параметр ?pr_files=… переключает демонстрационные состояния списка файлов.
test.beforeEach(async ({ page }) => {
  await page.addInitScript(() => {
    Object.assign(window, { AUTOREVIEW_API_BASE_URL: window.location.origin });
  });
  await page.route('**/api/v1/**', async route => {
    const response = responses.get(new URL(route.request().url()).pathname);
    if (response === undefined) {
      await route.fulfill({ status: 404 });
      return;
    }
    await route.fulfill({ json: response });
  });
});

test.describe('E2E: файлы Pull Request', () => {
  test('E2E-PRFILES-01: выбранный PR показывает файлы, пропуски и итог запуска', async ({ page }) => {
    const newCheck = new NewCheckPage(page);
    await page.goto('/');
    await expect(newCheck.prSelect).toHaveValue('128');
    await expect(newCheck.prFilesRows).toHaveCount(2);
    await expect(newCheck.prFilesSummary).toContainText('Изменено 2 файла');
    await expect(newCheck.prFilesSummary).toContainText('будет проверено 1');
    await expect(newCheck.prFilesCard).toContainText('пропущен: больше 1 МБ');
    await expect(newCheck.launchHint).toContainText('Будет проверено 1 файл');
    await expect(newCheck.startCheckButton).toBeEnabled();
  });

  test('E2E-PRFILES-02: без выбранного проекта файлов нет и запуск недоступен', async ({ page }) => {
    const newCheck = new NewCheckPage(page);
    await page.goto('/');
    await expect(newCheck.prFilesRows).toHaveCount(2);
    await newCheck.projectSelect.selectOption('');
    await expect(newCheck.prFilesRows.first()).toBeHidden();
    await expect(newCheck.prFilesCard.getByText('Выберите проект и Pull Request', { exact: false })).toBeVisible();
    await expect(newCheck.startCheckButton).toBeDisabled();
  });

  test('E2E-PRFILES-03: больше 50 файлов — «Показать ещё»', async ({ page }) => {
    const newCheck = new NewCheckPage(page);
    await page.goto('/?pr_files=many');
    await expect(newCheck.prFilesRows).toHaveCount(50);
    await expect(newCheck.prFilesMore).toHaveText('Показать ещё 13 файлов');
    await newCheck.prFilesMore.click();
    await expect(newCheck.prFilesRows).toHaveCount(63);
    await expect(newCheck.prFilesMore).toBeHidden();
  });

  test('E2E-PRFILES-04: нечего проверять — предупреждение и запуск недоступен', async ({ page }) => {
    const newCheck = new NewCheckPage(page);
    await page.goto('/?pr_files=nothing');
    await expect(newCheck.prFilesNothing).toBeVisible();
    await expect(newCheck.prFilesSummary).toContainText('будет проверено 0');
    await expect(newCheck.startCheckButton).toBeDisabled();
  });

  test('E2E-PRFILES-05: GitHub недоступен — ошибка с кнопкой «Повторить»', async ({ page }) => {
    const newCheck = new NewCheckPage(page);
    await page.goto('/?pr_files=unavailable');
    await expect(newCheck.prFilesError).toContainText('GitHub недоступен');
    await expect(newCheck.prFilesRetry).toBeVisible();
    await expect(newCheck.startCheckButton).toBeDisabled();
  });

  test('E2E-PRFILES-06: App отключён — ошибка без повтора', async ({ page }) => {
    const newCheck = new NewCheckPage(page);
    await page.goto('/?pr_files=app');
    await expect(newCheck.prFilesError).toContainText('Нет доступа к репозиторию');
    await expect(newCheck.prFilesRetry).toBeHidden();
  });
});
