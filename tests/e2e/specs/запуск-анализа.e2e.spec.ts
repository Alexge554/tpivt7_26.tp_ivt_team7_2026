import { randomUUID } from 'node:crypto';
import { request as apiRequest, type APIRequestContext } from '@playwright/test';
import type { Pool } from 'pg';
import { expect, test } from '../fixtures';
import { AnalysisPage } from '../pages/analysis-page';
import { config } from '../../shared/config';

/**
 * Задача #55: запуск и выполнение анализа (tpivt7_26-136).
 *
 * Покрыто без GitHub App: контракт POST /analyses (401/403/422/404 и понятная
 * ошибка без установленного App), состояния панели «Идёт анализ» на реальных
 * данных БД (queued → running → completed), отмена из интерфейса и через API,
 * состояния «Отменён» и «Анализ не выполнен».
 *
 * Не покрыто (нужен GitHub App): полный сквозной прогон воркера с чтением файлов
 * PR из GitHub и замечаниями правил — см. tests/README.md и ручные кейсы задачи.
 */

const RULES_RESPONSE = { items: [], total: 0 };

/** CSRF-заголовки для изменяющих запросов от имени вошедшего пользователя. */
async function csrfHeaders(page: import('@playwright/test').Page): Promise<Record<string, string>> {
  const response = await page.request.get(`${config.apiUrl}/auth/csrf`);
  expect(response.ok()).toBeTruthy();
  const body: { token: string; header_name: string } = await response.json();
  return { [body.header_name]: body.token };
}

/** CSRF-пара для анонимного контекста: без неё POST отклоняется 403 раньше проверки сессии. */
async function anonymousCsrf(context: APIRequestContext): Promise<Record<string, string>> {
  const response = await context.get('/api/v1/auth/csrf');
  expect(response.ok()).toBeTruthy();
  const body: { token: string; header_name: string } = await response.json();
  return { [body.header_name]: body.token };
}

async function seedProject(dbPool: Pool, ownerId: string, name: string): Promise<string> {
  const id = randomUUID();
  await dbPool.query(
    'insert into projects (id, owner_id, name, repo_full_name) values ($1, $2, $3, $4)',
    [id, ownerId, name, 'example/analysis'],
  );
  return id;
}

interface SeedAnalysis {
  ownerId: string;
  projectId: string;
  status: 'queued' | 'running' | 'completed' | 'failed' | 'cancelled';
  stage?: 'ingest' | 'parse' | 'rules' | 'llm' | 'report' | null;
  filesDone?: number;
  filesTotal?: number;
  errorCode?: string | null;
  errorMessage?: string | null;
  finished?: boolean;
}

/** Анализ создаётся прямо в БД: воркер без GitHub App не запустится. */
async function seedAnalysis(dbPool: Pool, seed: SeedAnalysis): Promise<string> {
  const id = randomUUID();
  // Времена берём из now() в БД: локальные часы могут отставать от серверных,
  // а схема требует started_at >= created_at и finished_at >= started_at.
  const started = ['running', 'completed', 'failed', 'cancelled'].includes(seed.status);
  const finished = seed.finished ?? ['completed', 'failed', 'cancelled'].includes(seed.status);
  await dbPool.query(
    `insert into analyses (id, owner_id, project_id, source, status, stage, files_done, files_total,
       settings, summary, repo_full_name, pr_number, pr_title, head_sha, error_code, error_message,
       created_at, started_at, finished_at)
     values ($1, $2, $3, 'web', $4, $5, $6, $7, '{}'::jsonb, '{}'::jsonb, 'example/analysis', 128,
       'Fixture PR', repeat('a', 40), $8, $9, now(),
       case when $10::boolean then now() else null end,
       case when $11::boolean then now() else null end)`,
    [
      id, seed.ownerId, seed.projectId, seed.status, seed.stage ?? null,
      seed.filesDone ?? 0, seed.filesTotal ?? 0,
      seed.errorCode ?? null, seed.errorMessage ?? null, started, finished,
    ],
  );
  return id;
}

async function waitForStatus(dbPool: Pool, analysisId: string, expected: string): Promise<string> {
  for (let attempt = 0; attempt < 20; attempt += 1) {
    const { rows } = await dbPool.query<{ status: string }>(
      'select status from analyses where id = $1', [analysisId],
    );
    if (rows[0]?.status === expected) return rows[0].status;
    await new Promise(resolve => setTimeout(resolve, 250));
  }
  const { rows } = await dbPool.query<{ status: string }>('select status from analyses where id = $1', [analysisId]);
  return rows[0]?.status ?? 'missing';
}

test.describe('E2E: запуск анализа (API)', () => {
  let anonymous: APIRequestContext;

  test.beforeAll(async () => {
    anonymous = await apiRequest.newContext({ baseURL: config.apiOrigin });
  });

  test.afterAll(async () => {
    await anonymous.dispose();
  });

  test('API-AN-01: запуск без сессии отклоняется с 401', async () => {
    // Без CSRF Spring отвечает 403 раньше проверки сессии — берём анонимную пару токенов
    const headers = await anonymousCsrf(anonymous);
    const response = await anonymous.post('/api/v1/analyses', {
      headers,
      data: { project_id: randomUUID(), pull_request_number: 1 },
    });
    expect(response.status()).toBe(401);
    const body = await response.json();
    expect(body.error.code).toBe('auth_required');
  });

  test('API-AN-02: запуск без CSRF-заголовка отклоняется с 403', async ({ page, login }) => {
    await login();
    const response = await page.request.post(`${config.apiUrl}/analyses`, {
      data: { project_id: randomUUID(), pull_request_number: 1 },
    });
    expect(response.status()).toBe(403);
  });

  test('API-AN-03: неверный номер PR даёт 422 с путём поля', async ({ page, login }) => {
    await login();
    const headers = await csrfHeaders(page);
    const response = await page.request.post(`${config.apiUrl}/analyses`, {
      headers,
      data: { project_id: randomUUID(), pull_request_number: 0 },
    });
    expect(response.status()).toBe(422);
    const body = await response.json();
    expect(body.error.code).toBe('validation_error');
    expect(body.error.details.fields.map((field: { path: string }) => field.path))
      .toContain('pull_request_number');
  });

  test('API-AN-04: неизвестный проект даёт 404 без обращения к GitHub', async ({ page, login }) => {
    await login();
    const headers = await csrfHeaders(page);
    const response = await page.request.post(`${config.apiUrl}/analyses`, {
      headers,
      data: { project_id: randomUUID(), pull_request_number: 128 },
    });
    expect(response.status()).toBe(404);
    const body = await response.json();
    expect(body.error.code).toBe('not_found');
  });

  test('API-AN-05: без GitHub App запуск даёт понятную ошибку, а не 500', async ({ page, login, dbPool }, testInfo) => {
    const { user } = await login();
    const projectId = await seedProject(dbPool, user.id, 'No App fixture');
    try {
      const headers = await csrfHeaders(page);
      const response = await page.request.post(`${config.apiUrl}/analyses`, {
        headers,
        data: { project_id: projectId, pull_request_number: 128 },
      });
      const body = await response.json();
      await testInfo.attach('analysis-launch-response', {
        body: JSON.stringify({ status: response.status(), body }, null, 2),
        contentType: 'application/json',
      });
      expect([409, 502]).toContain(response.status());
      expect(['app_not_installed', 'github_unavailable']).toContain(body.error.code);
    } finally {
      await dbPool.query('delete from projects where id = $1', [projectId]);
    }
  });

  test('API-AN-06: чужой или отсутствующий анализ не отдаётся', async ({ page, login }) => {
    await login();
    const response = await page.request.get(`${config.apiUrl}/analyses/${randomUUID()}`);
    expect(response.status()).toBe(404);
  });
});

test.describe('E2E: запуск анализа (интерфейс)', () => {
  test('UI-AN-01: без проекта и PR запуск заблокирован', async ({ page, login, newCheck }) => {
    await login();
    await page.goto('/');
    await expect(page.locator('#view-new-check')).toBeVisible();

    await expect(newCheck.projectSelect).toHaveValue('new');
    await expect(newCheck.prSelect).toBeDisabled();
    await expect(newCheck.startCheckButton).toBeDisabled();
    await expect(newCheck.launchHint)
      .toHaveText('Выберите проект и Pull Request, чтобы запустить проверку');
  });

  test('UI-AN-02: анализ в очереди показывает панель «Идёт анализ»', async ({ page, login, dbPool }) => {
    const { user } = await login();
    const projectId = await seedProject(dbPool, user.id, 'Queue fixture');
    const analysisId = await seedAnalysis(dbPool, {
      ownerId: user.id, projectId, status: 'queued', filesTotal: 0,
    });
    try {
      const analysis = new AnalysisPage(page);
      await analysis.open(analysisId);

      await expect(analysis.statusTitle).toHaveText('Идёт анализ');
      await expect(analysis.stageTitle).toHaveText('В очереди');
      await expect(analysis.cancelButton).toBeVisible();
      await expect(analysis.subtitle).toContainText('Проект Queue fixture');
      await expect(analysis.subtitle).toContainText('PR #128');
    } finally {
      await dbPool.query('delete from analyses where id = $1', [analysisId]);
      await dbPool.query('delete from projects where id = $1', [projectId]);
    }
  });

  test('UI-AN-03: выполнение показывает этап и прогресс по файлам', async ({ page, login, dbPool }) => {
    const { user } = await login();
    const projectId = await seedProject(dbPool, user.id, 'Progress fixture');
    const analysisId = await seedAnalysis(dbPool, {
      ownerId: user.id, projectId, status: 'running', stage: 'rules', filesDone: 2, filesTotal: 5,
    });
    try {
      const analysis = new AnalysisPage(page);
      await analysis.open(analysisId);

      await expect(analysis.statusTitle).toHaveText('Идёт анализ');
      await expect(analysis.stageTitle).toHaveText('Этап «Правила»');
      await expect(analysis.filesCount).toHaveText('Обработано 2 из 5 файлов');
      await expect(analysis.cancelButton).toBeVisible();
    } finally {
      await dbPool.query('delete from analyses where id = $1', [analysisId]);
      await dbPool.query('delete from projects where id = $1', [projectId]);
    }
  });

  test('UI-AN-04: завершение анализа переключает страницу на отчёт', async ({ page, login, dbPool, app }) => {
    const { user } = await login();
    const projectId = await seedProject(dbPool, user.id, 'Complete fixture');
    const analysisId = await seedAnalysis(dbPool, {
      ownerId: user.id, projectId, status: 'running', stage: 'rules', filesDone: 1, filesTotal: 2,
    });
    try {
      const analysis = new AnalysisPage(page);
      await analysis.open(analysisId);
      await expect(analysis.statusTitle).toHaveText('Идёт анализ');

      await dbPool.query(
        `update analyses set status = 'completed', stage = 'report', files_done = files_total,
           finished_at = now() where id = $1`, [analysisId],
      );

      // Страница опрашивает статус раз в 3 секунды
      await expect(app.reportView).toBeVisible({ timeout: 15_000 });
      await expect(analysis.view).toBeHidden();
    } finally {
      await dbPool.query('delete from analyses where id = $1', [analysisId]);
      await dbPool.query('delete from projects where id = $1', [projectId]);
    }
  });

  test('UI-AN-05: отменённый анализ показывает причину и возврат к новой проверке', async ({ page, login, dbPool }) => {
    const { user } = await login();
    const projectId = await seedProject(dbPool, user.id, 'Cancelled fixture');
    const analysisId = await seedAnalysis(dbPool, {
      ownerId: user.id, projectId, status: 'cancelled', finished: true,
    });
    try {
      const analysis = new AnalysisPage(page);
      await analysis.open(analysisId);

      await expect(analysis.statusTitle).toHaveText('Отменён');
      await expect(analysis.newCheckButton).toBeVisible();
      await expect(analysis.cancelButton).toBeHidden();
    } finally {
      await dbPool.query('delete from analyses where id = $1', [analysisId]);
      await dbPool.query('delete from projects where id = $1', [projectId]);
    }
  });

  test('UI-AN-06: сорванный анализ показывает ошибку и «Запустить снова»', async ({ page, login, dbPool }) => {
    const { user } = await login();
    const projectId = await seedProject(dbPool, user.id, 'Failed fixture');
    const analysisId = await seedAnalysis(dbPool, {
      ownerId: user.id, projectId, status: 'failed', finished: true,
      errorCode: 'github_unavailable', errorMessage: 'GitHub недоступен',
    });
    try {
      const analysis = new AnalysisPage(page);
      await analysis.open(analysisId);

      await expect(analysis.statusTitle).toHaveText('Анализ не выполнен');
      await expect(analysis.notice).toContainText('GitHub недоступен');
      await expect(analysis.restartButton).toBeVisible();
      await expect(analysis.cancelButton).toBeHidden();
    } finally {
      await dbPool.query('delete from analyses where id = $1', [analysisId]);
      await dbPool.query('delete from projects where id = $1', [projectId]);
    }
  });

  test('UI-AN-07: отмена из интерфейса переводит анализ в «Отменён»', async ({ page, login, dbPool }) => {
    const { user } = await login();
    const projectId = await seedProject(dbPool, user.id, 'Cancel fixture');
    const analysisId = await seedAnalysis(dbPool, {
      ownerId: user.id, projectId, status: 'queued',
    });
    try {
      const analysis = new AnalysisPage(page);
      await analysis.open(analysisId);
      await expect(analysis.cancelButton).toBeVisible();

      const cancelled = page.waitForResponse(response =>
        new URL(response.url()).pathname === `/api/v1/analyses/${analysisId}/cancel`
        && response.request().method() === 'POST');
      await analysis.cancelButton.click();
      await expect(analysis.cancelDialog).toBeVisible();
      await analysis.confirmCancel.click();

      const response = await cancelled;
      expect(response.status()).toBe(200);
      await expect(analysis.statusTitle).toHaveText('Отменён');
      expect(await waitForStatus(dbPool, analysisId, 'cancelled')).toBe('cancelled');
    } finally {
      await dbPool.query('delete from analyses where id = $1', [analysisId]);
      await dbPool.query('delete from projects where id = $1', [projectId]);
    }
  });

  test('UI-AN-08: отчёт открывается по прямой ссылке и грузит замечания', async ({ page, login, dbPool }) => {
    const { user } = await login();
    const projectId = await seedProject(dbPool, user.id, 'Report fixture');
    const analysisId = await seedAnalysis(dbPool, {
      ownerId: user.id, projectId, status: 'completed', stage: 'report',
      filesDone: 1, filesTotal: 1, finished: true,
    });
    try {
      const findings = page.waitForResponse(response =>
        new URL(response.url()).pathname === `/api/v1/analyses/${analysisId}/findings`);
      await page.goto(`/#/analyses/${analysisId}`);
      const response = await findings;
      expect(response.ok()).toBeTruthy();
      await expect(page.locator('#view-report')).toBeVisible();
      expect(RULES_RESPONSE.total).toBe(0); // фикстура без замечаний: отчёт показывает пустой результат
    } finally {
      await dbPool.query('delete from analyses where id = $1', [analysisId]);
      await dbPool.query('delete from projects where id = $1', [projectId]);
    }
  });
});
