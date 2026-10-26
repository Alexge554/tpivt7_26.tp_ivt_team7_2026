import { defineConfig, devices } from '@playwright/test';
import { config } from './shared/config';

/**
 * Конфигурация автотестов авторевьюера.
 *
 * Два проекта на одном раннере Playwright Test:
 *  - api — тесты backend (core) по HTTP, без браузера;
 *  - e2e — тесты веб-интерфейса (web) в браузере.
 *
 * E2E-сценарии регистрации и входа по паролю устарели: в backend этих эндпоинтов нет,
 * вход выполняется только через GitHub OAuth (см. core/docs/authentication.md).
 *
 * Переменные окружения читает shared/config.ts (dotenv подключает tests/.env):
 *  - BASE_URL        — адрес веб-интерфейса (E2E), по умолчанию http://localhost:3000;
 *  - API_URL         — origin backend без /api/v1, по умолчанию http://localhost:8080;
 *  - FRONTEND_ORIGIN — должен совпадать с FRONTEND_ORIGIN запущенного backend (CORS);
 *  - DB_URL, DB_USERNAME, DB_PASSWORD — БД backend для подготовки сессий в API-тестах;
 *  - BACKEND_READY   — включает E2E, которые ходят в backend;
 *  - LOGIN_MIN/MAX, PASSWORD_MIN/MAX — лимиты полей формы (только для устаревших E2E).
 *
 * API-тесты намеренно не пропускаются при недоступном backend: иначе прогон был бы
 * ложно-зелёным. Клиент падает с подсказкой, как поднять backend и БД.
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

  // Автозапуск backend здесь не настроен: core требует PostgreSQL, JDK 21 и параметры
  // GitHub OAuth App, а тесты не должны управлять его окружением. Запускайте backend
  // заранее (npm run backend:up) — API-тесты сообщат, если он недоступен.
  //
  // Если всё же понадобится webServer, учтите Maven Wrapper и обязательные переменные core:
  // webServer: {
  //   command: '..\\core\\mvnw.cmd -f ../core/pom.xml spring-boot:run', // в bash: ../core/mvnw
  //   cwd: '..',
  //   env: { DB_URL: '...', DB_USERNAME: '...', DB_PASSWORD: '...', GITHUB_CLIENT_ID: '...', GITHUB_CLIENT_SECRET: '...' },
  //   url: `${config.apiOrigin}/health`,
  //   reuseExistingServer: !process.env.CI,
  //   timeout: 120_000,
  // },
});
