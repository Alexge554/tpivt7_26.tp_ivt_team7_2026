import { expect, Page, test } from '@playwright/test';
import { DetailPage } from '../pages/detail-page';
import { ProjectPage } from '../pages/project-page';
import { QualityPage } from '../pages/quality-page';
import { ReportPage } from '../pages/report-page';

/**
 * Отметки замечаний (#116), подавления проекта и статусы в отчёте (#117), страница «Качество правил» (#122).
 * Ответы API подменяются через page.route и хранят состояние внутри теста: так проверяется, что интерфейс
 * отправляет правильные запросы и после перезагрузки показывает то, что сохранил сервер.
 * Контракт API: core/docs/api.md, разделы «Отметки и подавления» и «Качество правил».
 */

const analysisId = '7b0c3c2e-5a8f-4d1e-9a51-1f2e3d4c5b6a';
const projectId = '5b0c6f2e-8a41-4c7e-9d2a-3f6e1b7c9a10';
const findingId = (n: number) => `00000000-0000-4000-8000-${String(n).padStart(12, '0')}`;

type Mark = { type: string; comment: string | null; updated_at: string; fix_status?: string } | null;
type Finding = Record<string, unknown> & { id: string; suppressed: boolean; feedback: Mark };

interface State {
  isOwner: boolean;
  findings: Finding[];
  suppressions: Array<Record<string, unknown> & { id: string }>;
  reviews: Record<string, { status: string; issue_url: string | null }>;
  allowed: boolean;
  feedbackFails: boolean;
  requests: Array<{ method: string; path: string; body: unknown }>;
}

function finding(n: number, extra: Partial<Finding> = {}): Finding {
  return {
    id: findingId(n),
    rule_id: 'SEC-002',
    check_type: 'static',
    category: 'Security',
    severity: 'HIGH',
    confidence: 1,
    verified: null,
    file: `src/Repo${n}.java`,
    line_start: 10 + n,
    line_end: 10 + n,
    snippet: 'jdbc.query(sql + id)',
    message: `Замечание ${n}`,
    recommendation: 'Использовать параметры запроса',
    suggested_fix: null,
    suppressed: false,
    feedback: null,
    found_again: false,
    ...extra,
  };
}

function initialState(): State {
  return {
    isOwner: true,
    findings: [
      finding(1),
      finding(2, { rule_id: 'REL-001', category: 'Reliability', feedback: { type: 'fixed', comment: null, updated_at: '2026-12-01T10:00:00Z', fix_status: 'confirmed' } }),
      finding(3, { found_again: true }),
      finding(4, { suppressed: true, suppression_reason: 'comment' }),
      finding(5, { suppressed: true, suppression_reason: 'feedback' }),
    ],
    suppressions: [
      {
        id: 'a7c1e0d2-0000-4000-8000-000000000001', rule_id: 'REL-001', rule_title: 'Пустой catch', category: 'Reliability',
        file: 'src/LegacyImport.java', snippet: 'catch (IOException ignored) {}', comment: 'файл удаляется',
        created_by: { login: 'ivanov', avatar_url: null }, created_at: '2026-11-20T08:15:00Z',
        source: { analysis_id: analysisId, finding_id: findingId(9), pr_number: 7 },
      },
      {
        id: 'a7c1e0d2-0000-4000-8000-000000000002', rule_id: 'SEC-002', rule_title: 'Конкатенация данных в SQL-запросе',
        category: 'Security', file: 'src/ReportDao.java', snippet: 'jdbc.query("SELECT * FROM " + table)', comment: null,
        created_by: null, created_at: '2026-11-21T09:00:00Z', source: null,
      },
    ],
    reviews: {},
    allowed: true,
    feedbackFails: false,
    requests: [],
  };
}

const queue = [
  {
    id: 'f0000000-0000-4000-8000-000000000001', type: 'false_positive', comment: 'поток прерывается правильно',
    created_at: '2026-12-10T09:00:00Z', updated_at: '2026-12-10T09:00:00Z', finding_id: findingId(1), rule_id: 'REL-001',
    severity: 'MEDIUM', verified: true, confidence: 0.41, file: 'src/ImportJob.java', line_start: 77,
    snippet: 'catch (InterruptedException e) { Thread.currentThread().interrupt(); }', analysis_id: analysisId,
    repo: 'acme/shop', pr_number: 128, version: '0.9.3', llm_decision: 'rejected', llm_confidence: 0.41,
  },
  {
    id: 'f0000000-0000-4000-8000-000000000002', type: 'false_positive', comment: null,
    created_at: '2026-12-09T09:00:00Z', updated_at: '2026-12-09T09:00:00Z', finding_id: findingId(2), rule_id: 'SEC-002',
    severity: 'HIGH', verified: false, confidence: 0.7, file: 'src/orders.ts', line_start: 12,
    snippet: 'db.query(`SELECT * FROM orders ORDER BY ${col}`)', analysis_id: analysisId,
    repo: 'acme/shop', pr_number: 128, version: '0.9.3', llm_decision: 'no_answer', llm_confidence: null,
  },
];

const qualityRules = [
  { rule_id: 'SEC-002', title: 'Конкатенация данных в SQL-запросе', category: 'Security', findings: 41, false_positive: 6, fixed: 9, false_positive_rate: 0.4, llm: {}, llm_agreement: 0.75, unreviewed: 4 },
  { rule_id: 'REL-001', title: 'Пустой catch', category: 'Reliability', findings: 58, false_positive: 11, fixed: 7, false_positive_rate: 0.61, llm: {}, llm_agreement: 0.6, unreviewed: 9 },
  { rule_id: 'MNT-001', title: 'Высокая цикломатическая сложность', category: 'Maintainability', findings: 15, false_positive: 0, fixed: 0, false_positive_rate: null, llm: {}, llm_agreement: null, unreviewed: 0 },
];

function summary(state: State) {
  const hidden = state.findings.filter(item => item.suppressed);
  return {
    findings_total: state.findings.length - hidden.length,
    by_severity: { HIGH: state.findings.length - hidden.length },
    by_category: { Security: 3 },
    suppressed: {
      comment: hidden.filter(item => item.suppression_reason === 'comment').length,
      feedback: hidden.filter(item => item.suppression_reason === 'feedback').length,
    },
    fixes: { confirmed: 1, found_again: 1 },
    files_analyzed: 5, files_skipped: [], rules_disabled: [], rules_not_run_llm: [], duration_sec: 3,
  };
}

async function mockApi(page: Page, state: State) {
  await page.route('**/js/config.js', route => route.fulfill({
    contentType: 'application/javascript',
    body: 'window.AUTOREVIEW_API_BASE_URL = window.location.origin;',
  }));
  await page.route('**/api/v1/**', async route => {
    const request = route.request();
    const method = request.method();
    const { pathname, searchParams } = new URL(request.url());
    const body = request.postData() ? JSON.parse(request.postData()!) : null;
    if (method !== 'GET') state.requests.push({ method, path: pathname, body });

    if (pathname === '/api/v1/me') return route.fulfill({ json: { user: { login: 'ivanov' } } });
    if (pathname.endsWith('/csrf')) return route.fulfill({ json: { token: 'csrf', header_name: 'X-XSRF-TOKEN' } });
    if (pathname === '/api/v1/projects') {
      return route.fulfill({ json: { items: [{ id: projectId, name: 'shop', repo_full_name: 'acme/shop' }], total: 1 } });
    }
    if (pathname === `/api/v1/analyses/${analysisId}`) {
      return route.fulfill({
        json: {
          id: analysisId, project_id: projectId, status: 'completed', is_owner: state.isOwner,
          project: { id: projectId, name: 'shop', repo_full_name: 'acme/shop' },
          pull_request: { number: 128 }, finished_at: '2026-12-10T10:00:00Z', summary: summary(state),
        },
      });
    }
    if (pathname === `/api/v1/analyses/${analysisId}/findings`) {
      const withSuppressed = searchParams.get('include_suppressed') === 'true';
      const items = state.findings.filter(item => withSuppressed || !item.suppressed);
      const pageNumber = Number(searchParams.get('page') ?? 1);
      const size = Number(searchParams.get('page_size') ?? 50);
      return route.fulfill({ json: { items: items.slice((pageNumber - 1) * size, pageNumber * size), total: items.length, page: pageNumber, page_size: size } });
    }
    const feedbackMatch = /^\/api\/v1\/findings\/([^/]+)\/feedback$/.exec(pathname);
    if (feedbackMatch) {
      const item = state.findings.find(f => f.id === feedbackMatch[1]);
      if (!item) return route.fulfill({ status: 404 });
      if (state.feedbackFails) return route.fulfill({ status: 503, json: { error: { code: 'unavailable', message: 'нет' } } });
      if (method === 'DELETE') {
        item.feedback = null;
        return route.fulfill({ status: 204 });
      }
      item.feedback = { type: body.type, comment: body.comment, updated_at: '2026-12-13T10:00:00Z' };
      return route.fulfill({ json: item.feedback });
    }
    if (pathname.startsWith('/api/v1/findings/')) {
      const item = state.findings.find(f => pathname.endsWith(f.id));
      return item ? route.fulfill({ json: { ...item, code: null } }) : route.fulfill({ status: 404 });
    }
    if (pathname === `/api/v1/projects/${projectId}/suppressions`) {
      return route.fulfill({ json: { items: state.suppressions, total: state.suppressions.length } });
    }
    if (pathname.startsWith('/api/v1/suppressions/') && method === 'DELETE') {
      state.suppressions = state.suppressions.filter(item => !pathname.endsWith(item.id));
      return route.fulfill({ status: 204 });
    }
    if (pathname === '/api/v1/quality/access') return route.fulfill({ json: { allowed: state.allowed } });
    if (!state.allowed && pathname.startsWith('/api/v1/quality/')) return route.fulfill({ status: 404 });
    if (pathname === '/api/v1/quality/rules') {
      return route.fulfill({
        json: {
          from: searchParams.get('from'), to: searchParams.get('to'), items: qualityRules,
          totals: { findings: 114, false_positive: 17, fixed: 16, false_positive_rate: 0.52, llm: {}, llm_agreement: 0.7, unreviewed: 13 },
        },
      });
    }
    if (/^\/api\/v1\/quality\/rules\/[^/]+\/trend$/.test(pathname)) {
      return route.fulfill({
        json: {
          by_week: [
            { key: '2026-11-30', findings: 10, false_positive: 3, fixed: 1, false_positive_rate: 0.75 },
            { key: '2026-12-07', findings: 8, false_positive: 0, fixed: 0, false_positive_rate: null },
          ],
          by_version: [{ key: '0.9.3', findings: 18, false_positive: 3, fixed: 1, false_positive_rate: 0.75 }],
        },
      });
    }
    if (pathname === '/api/v1/quality/feedback') {
      const status = searchParams.get('status') ?? 'new';
      const items = queue
        .map(item => ({ ...item, review: state.reviews[item.id] ? { ...state.reviews[item.id], reviewer: 'ivanov', reviewed_at: '2026-12-13T10:00:00Z' } : null }))
        .filter(item => (status === 'new' ? !item.review : status === 'all' || item.review?.status === status));
      return route.fulfill({ json: { items, total: items.length, page: 1, page_size: 20 } });
    }
    const reviewMatch = /^\/api\/v1\/quality\/feedback\/([^/]+)\/review$/.exec(pathname);
    if (reviewMatch) {
      if (method === 'PUT') {
        state.reviews[reviewMatch[1]!] = { status: body.status, issue_url: body.issue_url };
        return route.fulfill({ json: {} });
      }
      delete state.reviews[reviewMatch[1]!];
      return route.fulfill({ status: 204 });
    }
    if (pathname.startsWith('/api/v1/quality/export/')) {
      const name = pathname.endsWith('rules.csv') ? 'quality-rules-2026-12-13.csv' : 'quality-feedback-2026-12-13.csv';
      return route.fulfill({
        status: 200,
        headers: { 'Content-Type': 'text/csv; charset=utf-8', 'Content-Disposition': `attachment; filename="${name}"` },
        body: '﻿rule_id,findings\r\nSEC-002,41\r\n',
      });
    }
    return route.fulfill({ json: { items: [] } });
  });
}

const posted = (state: State, method: string, part: string) =>
  state.requests.filter(r => r.method === method && r.path.includes(part));

test.describe('E2E: отметки замечаний (#116)', () => {
  test('E2E-FEEDBACK-01: «Ложное срабатывание» с комментарием сохраняется и видно после перезагрузки', async ({ page }) => {
    const state = initialState();
    await mockApi(page, state);
    const report = new ReportPage(page);
    const detail = new DetailPage(page);
    await page.goto(`/#/analyses/${analysisId}`);
    await report.rows.filter({ hasText: 'Замечание 1' }).click();
    await expect(detail.feedbackBox).toBeVisible();
    await expect(detail.clearFeedbackButton).toBeHidden();

    await detail.falsePositiveButton.click();
    const dialog = page.getByRole('dialog', { name: 'Почему это ложное срабатывание?' });
    await expect(dialog).toBeVisible();
    await expect(dialog.locator('textarea')).toHaveAttribute('maxlength', '500');
    await dialog.getByRole('button', { name: 'Отмена' }).click();
    await expect(dialog).toBeHidden();
    expect(posted(state, 'POST', '/feedback')).toHaveLength(0);

    await detail.falsePositiveButton.click();
    await dialog.locator('textarea').fill('таблица из белого списка');
    await dialog.getByRole('button', { name: 'Отметить' }).click();
    await expect(detail.feedbackStatus).toHaveText('Отметка сохранена');
    expect(posted(state, 'POST', `/findings/${findingId(1)}/feedback`)[0]!.body)
      .toEqual({ type: 'false_positive', comment: 'таблица из белого списка' });
    await expect(detail.badges).toContainText('Ложное срабатывание');
    await expect(detail.feedbackComment).toHaveText('Комментарий: таблица из белого списка');
    await expect(detail.clearFeedbackButton).toBeVisible();
    await expect(detail.falsePositiveButton).toBeHidden();
    await expect(report.rows.filter({ hasText: 'Замечание 1' })).toContainText('Ложное срабатывание');

    await page.reload();
    await expect(report.rows.filter({ hasText: 'Замечание 1' })).toContainText('Ложное срабатывание');
  });

  test('E2E-FEEDBACK-02: отметку можно сменить на «Исправлено» и снять', async ({ page }) => {
    const state = initialState();
    state.findings[0]!.feedback = { type: 'false_positive', comment: null, updated_at: '2026-12-12T10:00:00Z' };
    await mockApi(page, state);
    const report = new ReportPage(page);
    const detail = new DetailPage(page);
    const row = report.rows.filter({ hasText: 'Замечание 1' });
    await page.goto(`/#/analyses/${analysisId}`);
    await row.click();

    await detail.fixedButton.click();
    await expect(detail.feedbackStatus).toHaveText('Отметка сохранена');
    expect(posted(state, 'POST', `/findings/${findingId(1)}/feedback`)[0]!.body).toEqual({ type: 'fixed', comment: null });
    await expect(row).toContainText('Исправлено');
    await expect(row).not.toContainText('Ложное срабатывание');
    await expect(detail.fixedButton).toBeHidden();
    await expect(detail.falsePositiveButton).toBeVisible();

    await detail.clearFeedbackButton.click();
    await expect(detail.feedbackStatus).toHaveText('Отметка снята');
    expect(posted(state, 'DELETE', `/findings/${findingId(1)}/feedback`)).toHaveLength(1);
    await expect(row.locator('.report-feedback')).toHaveCount(0);
    await expect(detail.clearFeedbackButton).toBeHidden();
  });

  test('E2E-FEEDBACK-03: ошибка сохранения показана, чужой анализ без кнопок', async ({ page }) => {
    const state = initialState();
    state.feedbackFails = true;
    await mockApi(page, state);
    const report = new ReportPage(page);
    const detail = new DetailPage(page);
    await page.goto(`/#/analyses/${analysisId}`);
    await report.rows.filter({ hasText: 'Замечание 1' }).click();
    await detail.fixedButton.click();
    await expect(detail.feedbackStatus).toHaveText('Не удалось сохранить отметку. Попробуйте ещё раз');
    await expect(detail.fixedButton).toBeEnabled();
    await expect(report.rows.filter({ hasText: 'Замечание 1' }).locator('.report-feedback')).toHaveCount(0);

    state.isOwner = false;
    await page.reload();
    await report.rows.filter({ hasText: 'Замечание 1' }).click();
    await expect(detail.title).toBeVisible();
    await expect(detail.feedbackBox).toBeHidden();
  });
});

test.describe('E2E: подавления и статусы отметок (#117)', () => {
  test('E2E-SUPPR-01: подавление возвращается после подтверждения', async ({ page }) => {
    const state = initialState();
    await mockApi(page, state);
    const project = new ProjectPage(page);
    await page.goto(`/#/projects/${projectId}/settings`);
    await expect(project.title).toHaveText('shop');
    await expect(project.rows).toHaveCount(2);
    await expect(project.rows.first()).toContainText('файл удаляется');
    await expect(project.rows.first()).toContainText('ivanov');
    await expect(project.rows.nth(1)).toContainText('пользователь удалён');

    await project.fileFilter.fill('legacy');
    await expect(project.rows).toHaveCount(1);
    await project.fileFilter.fill('');
    await project.ruleFilter.selectOption('SEC-002');
    await expect(project.rows).toHaveCount(1);
    await project.ruleFilter.selectOption('all');

    await project.returnButton('src/LegacyImport.java').click();
    const dialog = page.getByRole('dialog', { name: 'Вернуть подавление?' });
    await expect(dialog).toContainText('Замечание снова будет показываться в новых проверках проекта');
    await dialog.getByRole('button', { name: 'Отмена' }).click();
    expect(posted(state, 'DELETE', '/suppressions/')).toHaveLength(0);

    await project.returnButton('src/LegacyImport.java').click();
    await dialog.getByRole('button', { name: 'Вернуть' }).click();
    await expect(project.status).toHaveText('Подавление возвращено');
    await expect(project.rows).toHaveCount(1);
    expect(posted(state, 'DELETE', '/suppressions/a7c1e0d2-0000-4000-8000-000000000001')).toHaveLength(1);

    await page.reload();
    await expect(project.rows).toHaveCount(1);
    await project.returnButton('src/ReportDao.java').click();
    await dialog.getByRole('button', { name: 'Вернуть' }).click();
    await expect(project.empty).toHaveText('В проекте нет подавленных замечаний. Они появляются, когда вы отмечаете замечание как ложное срабатывание');
  });

  test('E2E-SUPPR-02: в отчёте видны причины подавления, статусы «Исправлено» и сводка', async ({ page }) => {
    const state = initialState();
    await mockApi(page, state);
    const report = new ReportPage(page);
    await page.goto(`/#/analyses/${analysisId}`);
    await expect(report.rows).toHaveCount(3);
    await expect(page.locator('#report-summary-line')).toContainText('Подавлено 2: комментарием в коде — 1, отмечено ранее как ложное — 1');
    await expect(page.locator('#report-summary-line')).toContainText('Исправления: подтверждено 1, найдено снова 1');
    await expect(report.rows.filter({ hasText: 'Замечание 2' })).toContainText('Исправление подтверждено');
    await expect(report.rows.filter({ hasText: 'Замечание 3' })).toContainText('Найдено снова');

    await page.locator('#filter-suppressed').check();
    await expect(report.rows).toHaveCount(5);
    await expect(report.rows.filter({ hasText: 'Замечание 4' })).toContainText('Подавлено комментарием в коде');
    await expect(report.rows.filter({ hasText: 'Замечание 5' })).toContainText('Ложное срабатывание (отмечено ранее)');

    await page.locator('.report-project-link').click();
    await expect(page).toHaveURL(new RegExp(`#/projects/${projectId}/settings$`));
    await expect(new ProjectPage(page).rows).toHaveCount(2);
  });
});

test.describe('E2E: качество правил (#122)', () => {
  test('E2E-QUALITY-01: таблица, динамика правила и разбор отметки', async ({ page }) => {
    const state = initialState();
    await mockApi(page, state);
    const quality = new QualityPage(page);
    await page.goto('/');
    await expect(quality.navLink).toBeVisible();
    await quality.navLink.click();
    await expect(page).toHaveURL(/#\/quality$/);

    await expect(quality.ruleRows).toHaveCount(3);
    await expect(quality.ruleRows.first()).toHaveAttribute('data-rule', 'REL-001');
    await expect(quality.ruleRows.filter({ hasText: 'MNT-001' })).toContainText('—');
    await quality.sortBy('findings');
    await expect(quality.ruleRows.first()).toHaveAttribute('data-rule', 'REL-001');
    await quality.sortBy('findings');
    await expect(quality.ruleRows.first()).toHaveAttribute('data-rule', 'MNT-001');
    await quality.category.selectOption('Security');
    await expect(quality.ruleRows).toHaveCount(1);
    await quality.ruleRows.first().click();
    await expect(quality.trendTitle).toHaveText('Доля ложных срабатываний SEC-002');
    await expect(quality.bars).toHaveCount(3);
    await expect(quality.bars.nth(1)).toContainText('нет отметок');

    await expect(quality.queueCards).toHaveCount(2);
    const card = quality.queueCards.first();
    await expect(card).toContainText('Комментарий: поток прерывается правильно');
    await expect(card).toContainText('Модель отклонила · 41%');
    await expect(quality.queueCards.nth(1)).toContainText('Модель не ответила');

    await card.locator('input[name="issue_url"]').fill('https://example.com/task');
    await card.locator('select[name="status"]').selectOption('rule_bug');
    await card.getByRole('button', { name: 'Сохранить решение' }).click();
    await expect(card).toContainText('Ссылка должна вести на github.com');
    expect(posted(state, 'PUT', '/review')).toHaveLength(0);

    await card.locator('input[name="issue_url"]').fill('https://github.com/acme/autoreview/issues/150');
    await card.getByRole('button', { name: 'Сохранить решение' }).click();
    await expect(quality.exportStatus).toHaveText('Решение сохранено');
    expect(posted(state, 'PUT', `/quality/feedback/${queue[0]!.id}/review`)[0]!.body)
      .toEqual({ status: 'rule_bug', issue_url: 'https://github.com/acme/autoreview/issues/150' });
    await expect(quality.queueCards).toHaveCount(1);

    await quality.queueStatus.selectOption('all');
    await expect(quality.queueCards).toHaveCount(2);
    const reviewed = quality.queueCards.filter({ hasText: 'Решение: Ошибка правила' });
    await reviewed.getByRole('button', { name: 'Вернуть в новые' }).click();
    await expect(quality.exportStatus).toHaveText('Отметка возвращена в новые');
    expect(posted(state, 'DELETE', `/quality/feedback/${queue[0]!.id}/review`)).toHaveLength(1);
  });

  test('E2E-QUALITY-02: выгрузка CSV правил и отметок', async ({ page }) => {
    const state = initialState();
    await mockApi(page, state);
    const quality = new QualityPage(page);
    const exports: string[] = [];
    page.on('request', request => {
      if (request.url().includes('/quality/export/')) exports.push(new URL(request.url()).pathname + new URL(request.url()).search);
    });
    await page.goto('/#/quality');
    await expect(quality.ruleRows).toHaveCount(3);

    const rules = page.waitForEvent('download');
    await quality.exportRules.click();
    expect((await rules).suggestedFilename()).toBe('quality-rules-2026-12-13.csv');

    await quality.queueStatus.selectOption('all');
    const feedback = page.waitForEvent('download');
    await quality.exportFeedback.click();
    expect((await feedback).suggestedFilename()).toBe('quality-feedback-2026-12-13.csv');
    expect(exports.find(path => path.includes('feedback.csv'))).toContain('type=false_positive');
    expect(exports.find(path => path.includes('feedback.csv'))).not.toContain('status=');
  });

  test('E2E-QUALITY-03: без доступа пункта меню нет, страница закрыта', async ({ page }) => {
    const state = initialState();
    state.allowed = false;
    await mockApi(page, state);
    const quality = new QualityPage(page);
    await page.goto('/#/quality');
    await expect(quality.denied).toBeVisible();
    await expect(quality.navLink).toBeHidden();
    await expect(quality.ruleRows).toHaveCount(0);
  });
});
