import { defineConfig, devices } from '@playwright/test';
import { config } from './shared/config';

/**
 * Конфигурация автотестов авторевьюера.
 *
 * Два проекта на одном раннере Playwright Test:
 *  - api — API-тесты против core (без браузера, через request-контекст);
 *  - e2e — E2E-тесты веб-интерфейса web (через браузер).
 *
 * Переменные окружения читает shared/config.ts (dotenv подключает .env):
 *  - BASE_URL       — адрес веб-интерфейса (по умолчанию http://localhost:3000);
 *  - API_URL        — адрес API (по умолчанию http://localhost:3000/api);
 *  - BACKEND_READY  — false: тесты, зависящие от бэкенда, пропускаются;
 *  - LOGIN_MIN/MAX, PASSWORD_MIN/MAX — ограничения полей формы.
 */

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
      testDir: './api/specs',
      testMatch: '**/*.api.spec.ts',
      use: {
        baseURL: config.apiUrl,
      },
    },
    {
      name: 'e2e',
      testDir: './e2e/specs',
      testMatch: '**/*.e2e.spec.ts',
      use: {
        baseURL: config.baseUrl,
        ...devices['Desktop Chrome'],
      },
    },
  ],

  // Автозапуск backend для локальных прогонов.
  // Блок закомментирован: эндпоинты регистрации в core ещё не готовы (см. README,
  // раздел «Тесты регистрации»). Когда API появится, раскомментируйте и укажите
  // свой health-эндпоинт core.
  //
  // webServer: {
  //   command: 'mvn -f ../core/pom.xml spring-boot:run',
  //   url: `${process.env.API_URL ?? 'http://localhost:3000/api'}/health`,
  //   reuseExistingServer: !process.env.CI,
  //   timeout: 120_000,
  // },
});
