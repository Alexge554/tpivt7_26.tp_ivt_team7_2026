import { expect } from '../fixtures';
import { saveCategory, startAndWaitForReport, testForPullRequest } from '../fixtures/pull-request';

const file = 'qa/maintainability/ComplexityExample.java';
const test = testForPullRequest('MNT');

test('TC-MNT-07–09: настройки, отчёт и JSON при двух проверках одного PR', async ({
  page, pullRequest, newCheck, report, detail,
}) => {
  const { pr } = pullRequest;
  for (const enabled of [true, false]) {
    await test.step(enabled ? 'Сопровождаемость включена' : 'Сопровождаемость выключена', async () => {
      const { group, category, settings } = await saveCategory(
        newCheck, pullRequest, 'Maintainability', 'Сопровождаемость', enabled,
      );
      expect(category).toMatchObject({
        enabled,
        rules: [{ code: 'MNT-001', enabled, available: true, execution_available: true }],
      });
      const item = group.locator('.rule-item').filter({ hasText: 'MNT-001' });
      await expect(item.getByRole('checkbox')).toBeEnabled();
      await expect(item.getByRole('checkbox')).toBeChecked({ checked: enabled });
      if (enabled) {
        const opened = page.context().waitForEvent('page');
        await item.locator('.text-btn').click();
        const tab = await opened;
        try {
          await expect(tab).toHaveURL(/#\/rules\/MNT-001$/);
          await expect(tab.locator('.rule-title-id')).toHaveText('MNT-001');
          await expect(tab.locator('#view-rule-detail')).toContainText('MEDIUM от 16');
        } finally {
          await tab.close();
        }
      }

      const { id, request } = await startAndWaitForReport(newCheck, report);
      expect(request.postDataJSON().settings).toEqual(settings);
      const allRows = report.row('MNT-001');
      const row = allRows.filter({ has: page.locator(`.report-file[title="${file}"]`) });
      await expect(row).toHaveCount(enabled ? 1 : 0);
      const { body } = await report.downloadJson();
      const { analysis, findings } = body as {
        analysis: {
          id: string; status: string; pull_request: { number: number };
          summary: {
            findings_total: number; by_category: Record<string, number>;
            by_severity: Record<string, number>; rules_disabled: string[]; rules_not_implemented: string[];
          };
        };
        findings: { rule_id: string; category: string; severity: string; file: string; message: string; recommendation: string }[];
      };
      expect(analysis).toMatchObject({ id, status: 'completed', pull_request: { number: Number(pr) } });
      const maintainability = findings.filter(finding => finding.category === 'Maintainability');
      const fixtureFindings = maintainability.filter(finding => finding.file === file);
      expect(fixtureFindings).toHaveLength(enabled ? 1 : 0);
      if (!enabled) {
        expect(maintainability).toHaveLength(0);
        await expect(allRows).toHaveCount(0);
      }
      expect(analysis.summary.by_category.Maintainability ?? 0).toBe(maintainability.length);
      expect(analysis.summary.findings_total).toBe(findings.length);
      expect(analysis.summary.by_severity.LOW ?? 0).toBe(findings.filter(f => f.severity === 'LOW').length);
      await expect(report.stat('total')).toHaveText(String(analysis.summary.findings_total));
      await expect(report.stat('low')).toHaveText(String(analysis.summary.by_severity.LOW ?? 0));
      await expect(page.getByText(`Сопровождаемость: ${maintainability.length}`, { exact: true })).toBeVisible();
      expect(analysis.summary.rules_not_implemented).not.toContain('MNT-001');

      if (enabled) {
        expect(analysis.summary.rules_disabled).not.toContain('MNT-001');
        const finding = fixtureFindings[0];
        if (!finding) throw new Error('В JSON отсутствует замечание MNT-001');
        expect(finding).toMatchObject({
          rule_id: 'MNT-001', severity: 'LOW', file, line_start: 2, line_end: 15,
          suppressed: false, suggested_fix: null,
          message: 'Цикломатическая сложность метода `score`: 11 (порог 10). Ветвления: if 10.',
          recommendation: expect.stringContaining('Используйте ранние возвраты'),
        });
        await expect(row).toContainText('LOW');
        await expect(row.locator('.report-file')).toHaveAttribute('title', file);
        await expect(row.locator('.report-file')).toContainText('ComplexityExample.java:2');
        await row.click();
        await expect(detail.howFix).toHaveText(finding.recommendation);
        await expect(detail.whatWrong).toHaveText(finding.message);
        await expect(detail.badges).toContainText('Сопровождаемость');
      } else {
        expect(analysis.summary.rules_disabled).toContain('MNT-001');
        await expect(report.warningBanner).toContainText('MNT-001');
      }
      await test.info().attach(enabled ? 'MNT-001 enabled' : 'MNT-001 disabled', {
        body: JSON.stringify(body, null, 2), contentType: 'application/json',
      });
      await test.info().attach(enabled ? 'Отчёт с MNT-001' : 'Отчёт без MNT-001', {
        body: await page.screenshot(), contentType: 'image/png',
      });
    });
  }
});
