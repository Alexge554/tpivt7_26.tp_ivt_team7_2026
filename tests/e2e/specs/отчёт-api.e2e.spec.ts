import { randomUUID } from 'node:crypto';
import { expect, test as browserTest } from '@playwright/test';
import { test } from '../fixtures';
import { DetailPage } from '../pages/detail-page';
import { ReportPage } from '../pages/report-page';

const analysisId = '7b0c3c2e-5a8f-4d1e-9a51-1f2e3d4c5b6a';
const analysisPath = `/api/v1/analyses/${analysisId}`;
const analysis = {
  id: analysisId,
  status: 'completed',
  project: { name: 'Shop' },
  pull_request: { number: 128 },
  summary: {
    findings_total: 51, by_severity: { HIGH: 1, LOW: 50 }, by_category: { Security: 50, Accessibility: 1 },
    files_analyzed: 51, files_skipped: [], rules_disabled: [], rules_not_run_llm: [], duration_sec: 2,
  },
};
const findings = Array.from({ length: 51 }, (_, index) => ({
  id: `00000000-0000-4000-8000-${String(index).padStart(12, '0')}`,
  rule_id: index === 1 ? 'A11Y-006' : 'SEC-001',
  category: index === 1 ? 'Accessibility' : 'Security',
  severity: index === 0 ? 'HIGH' : 'LOW',
  file: index === 1 ? 'src/Login.tsx' : `src/File${index}.java`,
  line_start: 12,
  line_end: 12,
  message: 'Замечание из API списка',
  recommendation: 'Рекомендация из API списка',
  snippet: 'Сохранённая цитата',
  suppressed: false,
}));

browserTest.describe('E2E: отчёт с подменой ответов API', () => {
  browserTest.beforeEach(async ({ page }) => {
    await page.route('**/js/config.js', route => route.fulfill({
      contentType: 'application/javascript',
      body: 'window.AUTOREVIEW_API_BASE_URL = window.location.origin;',
    }));
    await page.route('**/api/v1/**', async route => {
      const { pathname, searchParams } = new URL(route.request().url());
      if (pathname === '/api/v1/me') return route.fulfill({ json: { user: { login: 'ivanov' } } });
      if (pathname === analysisPath) return route.fulfill({ json: analysis });
      if (pathname === `${analysisPath}/findings`) {
        const page = Number(searchParams.get('page'));
        const pageSize = Number(searchParams.get('page_size'));
        const severity = searchParams.getAll('severity');
        const category = searchParams.get('category');
        const items = findings.filter(item =>
          (!severity.length || severity.includes(item.severity)) && (!category || item.category === category)
        );
        if (pageSize > 100) return route.fulfill({ status: 422 });
        return route.fulfill({
          json: { items: items.slice((page - 1) * pageSize, page * pageSize), total: items.length, page, page_size: pageSize },
        });
      }
      if (pathname.startsWith('/api/v1/findings/')) {
        const item = findings.find(finding => pathname.endsWith(finding.id));
        if (!item) return route.fulfill({ status: 404 });
        return route.fulfill({
          json: {
            ...item,
            recommendation: 'Рекомендация из карточки API',
            code: item === findings[0] ? { start_line: 11, lines: ['Контекст', 'Строка замечания'] } : null,
          },
        });
      }
      return route.fulfill({ json: { items: [] } });
    });
  });

  browserTest('E2E-REPORT-API-01: шапка, пагинация и фильтр отчёта', async ({ page }) => {
    const report = new ReportPage(page);
    await page.goto(`/#/analyses/${analysisId}`);
    await expect(report.rows).toHaveCount(50);
    await expect(page.locator('#report-meta-info')).toContainText('Проект Shop · Pull Request #128');
    await page.locator('#report-page-next').click();
    await expect(report.rows).toHaveCount(1);
    await expect(report.rows.first()).toContainText('File50.java');
    await page.locator('#report-page-prev').click();
    await expect(report.rows).toHaveCount(50);

    await page.locator('#report-stats button[data-severity="HIGH"]').click();
    await expect(report.rows).toHaveCount(1);
    await expect(report.rows.first()).toContainText('File0.java');
    await expect(report.countLabel).toHaveText('Показано 1 из 51 замечания');
  });

  browserTest('E2E-REPORT-API-02: детали загружаются при открытии и перелистывании', async ({ page }) => {
    const report = new ReportPage(page);
    const detail = new DetailPage(page);
    const detailRequests: string[] = [];
    page.on('request', request => {
      const { pathname } = new URL(request.url());
      if (pathname.startsWith('/api/v1/findings/')) detailRequests.push(pathname.split('/').pop()!);
    });

    await page.goto(`/#/analyses/${analysisId}`);
    await expect(report.rows).toHaveCount(50);
    expect(detailRequests).toEqual([]);
    await report.rows.first().click();
    await expect(detail.code.locator('.error-line')).toContainText('Строка замечания');
    await expect(detail.howFix).toHaveText('Рекомендация из карточки API');
    expect(detailRequests).toEqual([findings[0]!.id]);
    await detail.nextButton.click();
    await expect(detail.code).toContainText('Сохранённая цитата');
    expect(detailRequests).toEqual([findings[0]!.id, findings[1]!.id]);
    await detail.backToReport.click();
    await expect(detail.title).toBeHidden();
    await expect(report.rows).toHaveCount(50);
  });

  browserTest('E2E-REPORT-API-06: «Доступность» в сводке, фильтре и деталях замечания', async ({ page }) => {
    const report = new ReportPage(page);
    const detail = new DetailPage(page);
    await page.setViewportSize({ width: 390, height: 844 });
    await page.goto(`/#/analyses/${analysisId}`);
    await expect(page.locator('#report-summary-line')).toContainText('Доступность: 1');
    await report.filterByCategory('Accessibility');
    await expect(report.rows).toHaveCount(1);
    await expect(page).toHaveURL(/category=Accessibility/);
    await page.reload();
    await expect(report.categoryFilter.locator('option:checked')).toHaveText('Доступность');
    await expect(report.rows).toHaveCount(1);
    await expect(report.row('A11Y-006')).toContainText('Login.tsx:12');
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
    await report.openIssue('A11Y-006');
    await expect(detail.badges).toContainText('Доступность');
    await expect(detail.howFix).toHaveText('Рекомендация из карточки API');
  });

  for (const [id, status, selector] of [
    ['03', 404, '#report-not-found'],
    ['04', 503, '#report-error'],
  ] as const) {
    browserTest(`E2E-REPORT-API-${id}: отчёт показывает состояние при ответе ${status}`, async ({ page }) => {
      await page.route('**/findings?**', route => route.fulfill({ status }));
      await page.goto(`/#/analyses/${analysisId}`);
      await expect(page.locator(selector)).toBeVisible();
      await expect(page.locator('#report-table-body tr')).toHaveCount(0);
    });
  }
});

test('E2E-REPORT-API-05: серверный JSON содержит весь отчёт при активном фильтре', async ({
  page, login, dbPool, report, detail,
}) => {
  const { user } = await login();
  const id = randomUUID();
  const createdAt = new Date();
  const date = createdAt.toISOString().slice(0, 10);
  await dbPool.query(`
    insert into analyses (id, owner_id, status, source, settings, summary, created_at, finished_at)
    values ($1, $2, 'completed', 'cli', '{}',
      '{"findings_total":2,"by_severity":{"HIGH":1,"LOW":1}}', $3, $3)
  `, [id, user.id, createdAt]);

  try {
    const { rows } = await dbPool.query<{ id: string; severity: string; suppressed: boolean }>(`
      with files as (
        insert into analysis_files (analysis_id, path, status, platform, size_bytes)
        values ($1, 'src/Example.java', 'analyzed', 'java', 32)
        returning id
      )
      insert into findings (analysis_id, file_id, rule_id, severity, line_start, line_end,
                            snippet, fingerprint, message, recommendation, suppressed, suppression_reason)
      select $1, files.id, 'SEC-001', fixture.severity, fixture.line, fixture.line,
             'Сохранённая строка', repeat('a', 64), 'Тестовое замечание', 'Тестовая рекомендация', fixture.suppressed,
             case when fixture.suppressed then 'comment' end
      from files cross join (values ('HIGH', 1, false), ('LOW', 2, false), ('LOW', 3, true))
        as fixture(severity, line, suppressed)
      returning id, severity, suppressed
    `, [id]);

    await page.goto(`/#/analyses/${id}`);
    await expect(report.rows).toHaveCount(2);
    await report.filterBySeverity('HIGH');
    await expect(report.rows).toHaveCount(1);
    await report.rows.first().click();
    await expect(detail.howFix).toHaveText('Тестовая рекомендация');
    await expect(detail.code).toContainText('Сохранённая строка');
    await detail.backToReport.click();
    await expect(report.severityFilter).toHaveText('HIGH');
    await expect(report.rows).toHaveCount(1);

    const { filename, body } = await report.downloadJson();
    expect(filename).toBe(`report-analysis-${date}.json`);
    expect(body).toHaveProperty('findings.length', 3);
    expect(body).toMatchObject({
      analysis: { id, status: 'completed' },
      findings: expect.arrayContaining(rows.map(row => expect.objectContaining(row))),
    });
  } finally {
    await dbPool.query('delete from analyses where id = $1', [id]);
  }
});
