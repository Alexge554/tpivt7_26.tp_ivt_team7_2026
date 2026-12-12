import { randomUUID } from 'node:crypto';
import type { Pool } from 'pg';
import { test as base } from './index';
import { AnalysisPage } from '../pages/analysis-page';

interface SeedAnalysis {
  status: 'queued' | 'running' | 'completed' | 'failed' | 'cancelled';
  stage?: 'ingest' | 'parse' | 'rules' | 'llm' | 'report' | null;
  filesDone?: number;
  filesTotal?: number;
  errorCode?: string | null;
  errorMessage?: string | null;
}

/** Анализ создаётся прямо в БД: воркер без GitHub App не запустится. */
async function insertAnalysis(dbPool: Pool, ownerId: string, projectId: string, seed: SeedAnalysis) {
  const id = randomUUID();
  // Времена берём из now() в БД: локальные часы могут отставать от серверных,
  // а схема требует started_at >= created_at и finished_at >= started_at.
  const started = ['running', 'completed', 'failed', 'cancelled'].includes(seed.status);
  const finished = ['completed', 'failed', 'cancelled'].includes(seed.status);
  await dbPool.query(
    `insert into analyses (id, owner_id, project_id, source, status, stage, files_done, files_total,
       settings, summary, repo_full_name, pr_number, pr_title, head_sha, error_code, error_message,
       created_at, started_at, finished_at)
     values ($1, $2, $3, 'web', $4, $5, $6, $7, '{}'::jsonb, '{}'::jsonb, 'example/analysis', 128,
       'Fixture PR', repeat('a', 40), $8, $9, now(),
       case when $10::boolean then now() else null end,
       case when $11::boolean then now() else null end)`,
    [
      id, ownerId, projectId, seed.status, seed.stage ?? null,
      seed.filesDone ?? 0, seed.filesTotal ?? 0,
      seed.errorCode ?? null, seed.errorMessage ?? null, started, finished,
    ],
  );
  return id;
}

type AnalysisFixtures = {
  analysis: AnalysisPage;
  createProject: (name: string) => Promise<{ projectId: string; ownerId: string }>;
  createAnalysis: (name: string, seed: SeedAnalysis) => Promise<string>;
};

export const test = base.extend<AnalysisFixtures>({
  createAnalysis: async ({ createProject, dbPool }, use) => {
    await use(async (name, seed) => {
      const { projectId, ownerId } = await createProject(name);
      return insertAnalysis(dbPool, ownerId, projectId, seed);
    });
  },

  analysis: async ({ page }, use) => use(new AnalysisPage(page)),

  createProject: async ({ login, dbPool }, use) => {
    const { user } = await login();
    const ids: string[] = [];
    try {
      await use(async name => {
        const projectId = randomUUID();
        await dbPool.query(
          'insert into projects (id, owner_id, name, repo_full_name) values ($1, $2, $3, $4)',
          [projectId, user.id, name, 'example/analysis'],
        );
        ids.push(projectId);
        return { projectId, ownerId: user.id };
      });
    } finally {
      // Связанные анализы удаляются по ON DELETE CASCADE, в том числе при ошибке теста.
      await dbPool.query('delete from projects where owner_id = $1 and id = any($2::uuid[])', [user.id, ids]);
    }
  },
});

export { expect } from './index';
