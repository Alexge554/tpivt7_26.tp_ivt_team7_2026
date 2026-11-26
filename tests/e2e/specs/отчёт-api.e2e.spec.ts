import { readFile } from 'node:fs/promises';
import { expect, test } from '@playwright/test';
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
    findings_total: 51, by_severity: { HIGH: 1, LOW: 50 }, by_category: { Security: 51 },
    files_analyzed: 51, files_skipped: [], rules_disabled: [], rules_not_run_llm: [], duration_sec: 2,
  },
};
const findings = Array.from({ length: 51 }, (_, index) => ({
  id: `00000000-0000-4000-8000-${String(index).padStart(12, '0')}`,
  rule_id: 'SEC-001',
  category: 'Security',
  severity: index === 0 ? 'HIGH' : 'LOW',
  file: `src/File${index}.java`,
  line_start: 12,
  line_end: 12,
  message: 'Замечание из API списка',
  recommendation: 'Рекомендация из API списка',
  snippet: 'Сохранённая цитата',
}));
const filename = 'report-Shop-pr128-2026-11-26.json';
const fullReport = { analysis, findings };

test.describe('E2E: отчёт через API', () => {
  test.beforeEach(async ({ page }) => {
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
        const items = findings.filter(item => !severity.length || severity.includes(item.severity));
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
      if (pathname === `${analysisPath}/report.json`) {
        return route.fulfill({ json: fullReport, headers: { 'Content-Disposition': `attachment; filename="${filename}"` } });
      }
      return route.fulfill({ json: { items: [] } });
    });
  });

  test('список, карточка и выгрузка работают с ответами API', async ({ page }) => {
    const report = new ReportPage(page);
    const detail = new DetailPage(page);
    const detailRequests: string[] = [];
    page.on('request', request => {
      const { pathname } = new URL(request.url());
      if (pathname.startsWith('/api/v1/findings/')) detailRequests.push(pathname.split('/').pop()!);
    });

    await page.goto(`/#/analyses/${analysisId}`);
    await expect(report.rows).toHaveCount(50);
    await expect(page.locator('#report-meta-info')).toContainText('Проект Shop · Pull Request #128');
    await page.locator('#report-page-next').click();
    await expect(report.rows).toHaveCount(1);
    await expect(report.rows.first()).toContainText('File50.java');
    await page.locator('#report-page-prev').click();
    await expect(report.rows).toHaveCount(50);

    await report.rows.first().click();
    await expect(detail.code.locator('.error-line')).toContainText('Строка замечания');
    await expect(detail.howFix).toHaveText('Рекомендация из карточки API');
    expect(detailRequests).toEqual([findings[0]!.id]);
    await detail.nextButton.click();
    await expect(detail.code).toContainText('Сохранённая цитата');
    expect(detailRequests).toEqual([findings[0]!.id, findings[1]!.id]);
    await detail.backToReport.click();

    await page.locator('#report-stats button[data-severity="HIGH"]').click();
    await expect(report.rows).toHaveCount(1);

    const downloaded = page.waitForEvent('download');
    await report.exportJsonButton.click();
    const download = await downloaded;
    expect(download.suggestedFilename()).toBe(filename);
    expect(JSON.parse(await readFile(await download.path(), 'utf8'))).toEqual(fullReport);
  });

  for (const status of [404, 503]) {
    test(`ошибка списка ${status} отображается в отчёте`, async ({ page }) => {
      await page.route('**/findings?**', route => route.fulfill({ status }));
      await page.goto(`/#/analyses/${analysisId}`);
      const message = status === 404 ? page.locator('#report-not-found') : page.locator('#report-error');
      await expect(message).toBeVisible();
    });
  }
});
