import { test as base } from '@playwright/test';
import type { Pool } from 'pg';
import { ApiClient } from '../clients/клиент-api';
import { createPool, SessionFactory } from '../support/сессии';
import { openGithubSession } from '../support/github-oauth';
import type { GithubSession } from '../support/github-oauth';

type ApiFixtures = {
  /** HTTP-клиент backend со своим cookie-jar на каждый тест (гость) */
  api: ApiClient;
  /** Пользователи и сессии напрямую в БД + очистка после теста */
  sessions: SessionFactory;
};

type WorkerFixtures = {
  /** Один пул на worker: создаётся лениво и закрывается после прогона воркера */
  dbPool: Pool;
  /** Настоящая сессия из GitHub OAuth: один вход на worker, только для тестов, которым он нужен */
  githubSession: GithubSession;
};

export const test = base.extend<ApiFixtures, WorkerFixtures>({
  dbPool: [
    async ({}, use) => {
      const pool = createPool();
      await use(pool);
      await pool.end();
    },
    { scope: 'worker' },
  ],

  githubSession: [
    async ({ browser }, use) => {
      const session = await openGithubSession(browser);
      await use(session);
      await session.close();
    },
    { scope: 'worker' },
  ],

  api: async ({}, use) => {
    const client = await ApiClient.create();
    await use(client);
    await client.dispose();
  },

  sessions: async ({ dbPool }, use) => {
    const sessions = new SessionFactory(dbPool);
    await use(sessions);
    await sessions.cleanup();
  },
});

export { expect } from '@playwright/test';
