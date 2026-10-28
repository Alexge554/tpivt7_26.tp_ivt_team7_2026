import { test as base } from '@playwright/test';
import type { Pool } from 'pg';
import { config } from '../../shared/config';
import { createPool, SessionFactory } from '../../api/support/сессии';
import type { SessionOptions, TestSession, TestUser } from '../../api/support/сессии';
import { App } from '../pages/app';
import { DetailPage } from '../pages/detail-page';
import { Header } from '../pages/header';
import { NewCheckPage } from '../pages/new-check-page';
import { ReportPage } from '../pages/report-page';
import { assertE2EEnvironment, setSessionCookie } from '../support/окружение';
import { startAnalysis } from '../support/поток';

export type Login = (
  overrides?: Partial<TestUser>,
  options?: SessionOptions,
) => Promise<TestSession>;

type E2EFixtures = {
  /** Само приложение: экраны и детерминированный старт */
  app: App;
  header: Header;
  newCheck: NewCheckPage;
  report: ReportPage;
  detail: DetailPage;

  /** Пользователи и сессии напрямую в БД (GitHub OAuth в автотесте не воспроизвести) */
  sessions: SessionFactory;
  /** Создаёт сессию в БД и подкладывает её cookie в браузер; навигации не выполняет */
  login: Login;

  /** Уже вошедший пользователь с открытым приложением */
  authenticated: TestSession;
  /** Вошедший пользователь на экране отчёта (анализ доведён до конца) */
  reportReady: TestSession;
};

type WorkerFixtures = {
  /** Один пул на worker: закрывается после прогона воркера */
  dbPool: Pool;
};

export const test = base.extend<E2EFixtures, WorkerFixtures>({
  dbPool: [
    async ({}, use) => {
      const pool = createPool();
      await use(pool);
      await pool.end();
    },
    { scope: 'worker' },
  ],

  sessions: async ({ dbPool }, use) => {
    const sessions = new SessionFactory(dbPool);
    await use(sessions);
    await sessions.cleanup();
  },

  page: async ({ page }, use) => {
    // Проверяем конфигурацию до первого запроса: иначе ошибка CORS выглядит как «не вошёл»
    assertE2EEnvironment();

    // Frontend по умолчанию ходит на http://localhost:8080; подставляем API_URL из tests/.env
    await page.addInitScript((url) => {
      (window as Window & { AUTOREVIEW_API_URL?: string }).AUTOREVIEW_API_URL = url;
    }, config.apiOrigin);

    await use(page);
  },

  login: async ({ context, sessions }, use) => {
    const login: Login = async (overrides, options) => {
      const account = await sessions.createActiveSession(overrides, options);
      await setSessionCookie(context, account.token);
      return account;
    };

    await use(login);
  },

  app: async ({ page }, use) => use(new App(page)),
  header: async ({ page }, use) => use(new Header(page)),
  newCheck: async ({ page }, use) => use(new NewCheckPage(page)),
  report: async ({ page }, use) => use(new ReportPage(page)),
  detail: async ({ page }, use) => use(new DetailPage(page)),

  authenticated: async ({ app, login }, use) => {
    const account = await login();
    await app.open('authenticated');
    await use(account);
  },

  reportReady: async ({ app, newCheck, authenticated }, use) => {
    await startAnalysis(app, newCheck);
    await use(authenticated);
  },
});

export { expect } from '@playwright/test';
