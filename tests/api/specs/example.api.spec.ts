import { test, expect } from '@playwright/test';

/**
 * Пример API-теста. Настоящие тесты будут добавлены позже.
 * Запуск: npm run test:api
 */
test.describe.skip('пример: core API', () => {
  test('GET /health возвращает status = ok', async ({ request }) => {
    const response = await request.get('/health');

    expect(response.ok()).toBeTruthy();
    expect(await response.json()).toEqual({ status: 'ok' });
  });
});
