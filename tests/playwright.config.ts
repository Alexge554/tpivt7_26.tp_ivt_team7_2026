import { defineConfig, devices } from '@playwright/test';

/**
 * Конфигурация автотестов авторевьюера.
 *
 * Два проекта на одном раннере Playwright Test:
 *  - api — API-тесты против core (без браузера, через request-контекст);
 *  - e2e — E2E-тесты веб-интерфейса web (через браузер).
 *
 * Переменные окружения (см. .env.example):
 *  - CORE_BASE_URL — адрес backend (по умолчанию http://localhost:8080);
 *  - WEB_BASE_URL  — адрес веб-интерфейса (по умолчанию http://localhost:5173).
 */
const coreBaseUrl = process.env.CORE_BASE_URL ?? 'http://localhost:8080';
const webBaseUrl = process.env.WEB_BASE_URL ?? 'http://localhost:5173';

export default defineConfig({
  testDir: '.',
  fullyParallel: true,
  forbidOnly: !!process.env.CI,
  retries: process.env.CI ? 2 : 0,
  workers: process.env.CI ? 2 : undefined,
  reporter: [['html', { open: 'never' }], ['junit', { outputFile: 'test-results/junit.xml' }]],

  // Общие настройки для всех проектов.
  use: {
    trace: 'on-first-retry',
    screenshot: 'only-on-failure',
  },

  projects: [
    {
      name: 'api',
      testDir: './api',
      use: {
        baseURL: coreBaseUrl,
      },
    },
    {
      name: 'e2e',
      testDir: './e2e',
      use: {
        baseURL: webBaseUrl,
        ...devices['Desktop Chrome'],
      },
    },
  ],

  // Автозапуск backend для локальных прогонов.
  // Закомментировано, пока тестов нет: включите, когда появятся API-тесты,
  // требующие запущенный core (см. tests/README.md, раздел «Запуск»).
  //
  // webServer: {
  //   command: 'mvn -f ../core/pom.xml spring-boot:run',
  //   url: `${coreBaseUrl}/health`,
  //   reuseExistingServer: !process.env.CI,
  //   timeout: 120_000,
  // },
});
