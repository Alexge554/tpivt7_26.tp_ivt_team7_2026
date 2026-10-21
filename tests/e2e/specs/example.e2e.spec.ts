import { test, expect } from '@playwright/test';

/**
 * Пример E2E-теста. Настоящие тесты будут добавлены после появления web-интерфейса.
 * Запуск: npm run test:e2e
 */
test.describe.skip('пример: web UI', () => {
  test('главная страница открывается', async ({ page }) => {
    await page.goto('/');

    await expect(page).toHaveTitle(/Авторевьюер/);
  });
});
