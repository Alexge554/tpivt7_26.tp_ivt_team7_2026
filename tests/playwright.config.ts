import { defineConfig, devices } from '@playwright/test';
import { config } from './shared/config';

/**
 * Конфигурация автотестов авторевьюера.
 *
 * Два проекта на одном раннере Playwright Test:
 *  - api — тесты backend (core) по HTTP, без браузера;
 *  - e2e — тесты связанного веб-интерфейса (web + core) в браузере.
 *
 * E2E проверяют именно интеграцию: frontend ходит в backend по CORS с cookie
 * сессии, поэтому им нужны запущенные backend и его PostgreSQL. Сессия для теста
 * готовится напрямую в БД (GitHub OAuth в автотесте не воспроизвести), а сам
 * интерфейс отдаёт статический сервер ниже — отдельно поднимать frontend не нужно.
 *
 * Переменные окружения читает shared/config.ts (dotenv подключает tests/.env):
 *  - BASE_URL        — адрес веб-интерфейса (E2E), по умолчанию http://localhost:3000;
 *  - API_URL         — origin backend без /api/v1, по умолчанию http://localhost:8080;
 *  - FRONTEND_ORIGIN — должен совпадать с FRONTEND_ORIGIN запущенного backend (CORS);
 *  - DB_URL, DB_USERNAME, DB_PASSWORD — БД backend для подготовки сессий;
 *  - GITHUB_TEST_*   — настоящий OAuth-вход только для API-тестов (см. README).
 *
 * API- и E2E-тесты намеренно не пропускаются при недоступном backend: иначе прогон
 * был бы ложно-зелёным. Клиенты падают с подсказкой, как поднять backend и БД.
 */

export default defineConfig({
  testDir: '.',
  fullyParallel: true,
  forbidOnly: !!process.env.CI,
  retries: process.env.CI ? 2 : 0,
  workers: process.env.CI ? 2 : undefined,
  // list — чтобы в консоли было видно статус каждого теста, включая известные дефекты (x),
  // иначе сводка «N passed» скрывает ожидаемые падения
  reporter: [['list'], ['html', { open: 'never' }], ['junit', { outputFile: 'test-results/junit.xml' }]],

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
        baseURL: config.apiOrigin,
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

  // Frontend для E2E: отдаём web/ локальным сервером на BASE_URL.
  // Если frontend уже запущен (docker compose frontend), сервер переиспользуется.
  webServer: {
    command: 'node ./scripts/serve-web.mjs',
    url: config.baseUrl,
    reuseExistingServer: !process.env.CI,
    timeout: 30_000,
  },

  // Backend автоматически не запускается: ему нужны PostgreSQL и параметры GitHub OAuth.
  // Запускайте заранее (npm run backend:up) — тесты сообщат, если он недоступен.
});
