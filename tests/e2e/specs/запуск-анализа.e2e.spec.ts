import { randomUUID } from 'node:crypto';
import { request as apiRequest, type APIRequestContext } from '@playwright/test';
import { expect, test } from '../fixtures/analysis';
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

async function csrfHeaders(context: APIRequestContext): Promise<Record<string, string>> {
  const response = await context.get(`${config.apiUrl}/auth/csrf`);
  expect(response.ok()).toBeTruthy();
  const body: { token: string; header_name: string } = await response.json();
  return { [body.header_name]: body.token };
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
    const headers = await csrfHeaders(anonymous);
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
    const headers = await csrfHeaders(page.request);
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
    const headers = await csrfHeaders(page.request);
    const response = await page.request.post(`${config.apiUrl}/analyses`, {
      headers,
      data: { project_id: randomUUID(), pull_request_number: 128 },
    });
    expect(response.status()).toBe(404);
    const body = await response.json();
    expect(body.error.code).toBe('not_found');
  });

  test('API-AN-05: без GitHub App запуск даёт понятную ошибку, а не 500', async ({ page, createProject }, testInfo) => {
    const { projectId } = await createProject('No App fixture');
    const headers = await csrfHeaders(page.request);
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

  test('UI-AN-02: анализ в очереди показывает панель «Идёт анализ»', async ({ analysis, createAnalysis }) => {
    const analysisId = await createAnalysis('Queue fixture', {
      status: 'queued', filesTotal: 0,
    });
    await analysis.open(analysisId);

    await expect(analysis.statusTitle).toHaveText('Идёт анализ');
    await expect(analysis.stageTitle).toHaveText('В очереди');
    await expect(analysis.cancelButton).toBeVisible();
    await expect(analysis.subtitle).toContainText('Проект Queue fixture');
    await expect(analysis.subtitle).toContainText('PR #128');
  });

  test('UI-AN-03: выполнение показывает этап и прогресс по файлам', async ({ analysis, createAnalysis }) => {
    const analysisId = await createAnalysis('Progress fixture', {
      status: 'running', stage: 'rules', filesDone: 2, filesTotal: 5,
    });
    await analysis.open(analysisId);

    await expect(analysis.statusTitle).toHaveText('Идёт анализ');
    await expect(analysis.stageTitle).toHaveText('Этап «Правила»');
    await expect(analysis.filesCount).toHaveText('Обработано 2 из 5 файлов');
    await expect(analysis.cancelButton).toBeVisible();
  });

  test('UI-AN-04: завершение анализа переключает страницу на отчёт', async ({ analysis, createAnalysis, dbPool, app }) => {
    const analysisId = await createAnalysis('Complete fixture', {
      status: 'running', stage: 'rules', filesDone: 1, filesTotal: 2,
    });
    await analysis.open(analysisId);
    await expect(analysis.statusTitle).toHaveText('Идёт анализ');

    await dbPool.query(
      `update analyses set status = 'completed', stage = 'report', files_done = files_total,
         finished_at = now() where id = $1`, [analysisId],
    );

    // Страница опрашивает статус раз в 3 секунды
    await expect(app.reportView).toBeVisible({ timeout: 15_000 });
    await expect(analysis.view).toBeHidden();
  });

  test('UI-AN-05: отменённый анализ показывает причину и возврат к новой проверке', async ({ analysis, createAnalysis }) => {
    const analysisId = await createAnalysis('Cancelled fixture', {
      status: 'cancelled',
    });
    await analysis.open(analysisId);

    await expect(analysis.statusTitle).toHaveText('Отменён');
    await expect(analysis.newCheckButton).toBeVisible();
    await expect(analysis.cancelButton).toBeHidden();
  });

  test('UI-AN-06: сорванный анализ показывает ошибку и «Запустить снова»', async ({ analysis, createAnalysis }) => {
    const analysisId = await createAnalysis('Failed fixture', {
      status: 'failed',
      errorCode: 'github_unavailable', errorMessage: 'GitHub недоступен',
    });
    await analysis.open(analysisId);

    await expect(analysis.statusTitle).toHaveText('Анализ не выполнен');
    await expect(analysis.notice).toContainText('GitHub недоступен');
    await expect(analysis.restartButton).toBeVisible();
    await expect(analysis.cancelButton).toBeHidden();
  });

  test('UI-AN-07: отмена из интерфейса переводит анализ в «Отменён»', async ({ analysis, createAnalysis, dbPool, page }) => {
    const analysisId = await createAnalysis('Cancel fixture', {
      status: 'queued',
    });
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
    await expect.poll(async () => {
      const { rows } = await dbPool.query('select status from analyses where id = $1', [analysisId]);
      return rows[0]?.status;
    }).toBe('cancelled');
  });

  test('UI-AN-08: отчёт открывается по прямой ссылке и грузит замечания', async ({ page, createAnalysis }) => {
    const analysisId = await createAnalysis('Report fixture', {
      status: 'completed', stage: 'report',
      filesDone: 1, filesTotal: 1,
    });
    const findings = page.waitForResponse(response =>
      new URL(response.url()).pathname === `/api/v1/analyses/${analysisId}/findings`);
    await page.goto(`/#/analyses/${analysisId}`);
    const response = await findings;
    expect(response.ok()).toBeTruthy();
    await expect(page.locator('#view-report')).toBeVisible();
    expect(await response.json()).toMatchObject({ total: 0, items: [] });
  });
});
