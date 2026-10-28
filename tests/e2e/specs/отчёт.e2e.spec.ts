import { expect, test } from '../fixtures';

/** Отчёт: состав замечаний, фильтры, экспорт и переход в детали. */
test.describe('E2E: отчёт', () => {
  test('E2E-REPORT-01: отчёт показывает сводку и плашку отключённых правил', async ({
    reportReady, report,
  }) => {
    await expect(report.rows).toHaveCount(6);
    await expect(report.countLabel).toHaveText('Показано 6 из 6 замечаний');

    await expect(report.stat('total')).toHaveText('6');
    await expect(report.stat('critical')).toHaveText('1');
    await expect(report.stat('high')).toHaveText('2');
    await expect(report.stat('medium')).toHaveText('2');
    await expect(report.stat('low')).toHaveText('1');
    await expect(report.stat('info')).toHaveText('0');

    await expect(report.warningBanner).toBeVisible();
    await expect(report.warningBanner).toContainText('Не проверялись');
    await expect(report.warningBanner).toContainText('SEC-005');
    await expect(report.warningBanner).not.toContainText('SEC-001');
  });

  test('E2E-REPORT-02: фильтр по серьёзности оставляет только выбранные замечания', async ({
    reportReady, report,
  }) => {
    await report.filterBySeverity('HIGH');
    await expect(report.rows).toHaveCount(2);
    await expect(report.countLabel).toHaveText('Показано 2 из 6 замечаний');

    await report.filterBySeverity('CRITICAL');
    await expect(report.rows).toHaveCount(1);
    await expect(report.rows.first()).toContainText('SEC-002');

    await report.filterBySeverity('LOW');
    await expect(report.rows).toHaveCount(1);
    await expect(report.rows.first()).toContainText('MNT-001');

    await report.filterBySeverity('all');
    await expect(report.rows).toHaveCount(6);
  });

  test('E2E-REPORT-03: фильтр по файлу не зависит от регистра', async ({ reportReady, report }) => {
    await report.filterByPath('ORDERSERVICE');
    await expect(report.rows).toHaveCount(1);
    await expect(report.rows.first()).toContainText('PERF-001');

    await report.filterByPath('нет-такого-файла');
    await expect(report.rows).toHaveCount(0);
    await expect(report.countLabel).toHaveText('Показано 0 из 6 замечаний');

    await report.filterByPath('');
    await expect(report.rows).toHaveCount(6);
  });

  test('E2E-REPORT-04: сброс фильтров возвращает полный список', async ({ reportReady, report }) => {
    await report.filterBySeverity('MEDIUM');
    await report.filterByPath('OrderService');
    await expect(report.rows).toHaveCount(1);

    await report.resetFilters();

    await expect(report.rows).toHaveCount(6);
    await expect(report.severityFilter).toHaveValue('all');
    await expect(report.pathFilter).toHaveValue('');
  });

  test('E2E-REPORT-05: «Скачать JSON» отдаёт сформированный отчёт', async ({ reportReady, report }) => {
    const { filename, issues } = await report.downloadJson();

    expect(filename).toBe('report.json');
    expect(issues).toHaveLength(6);
    expect(issues.map((issue) => issue.rule)).toEqual([
      'SEC-002', 'SEC-001', 'SEC-004', 'PERF-001', 'REL-004', 'MNT-001',
    ]);
    expect(issues[0]).toMatchObject({
      severity: 'CRITICAL',
      file: 'src/main/java/app/UserRepository.java',
      line: 42,
      llmVerified: true,
    });
  });

  test('E2E-REPORT-06: замечание открывается и листается по порядку', async ({
    reportReady, app, report, detail,
  }) => {
    await report.openIssue('SEC-002');

    await expect(app.detailView).toBeVisible();
    await expect(detail.title).toContainText('SEC-002');
    await expect(detail.title).toContainText('Конкатенация данных в SQL-запросе');
    await expect(detail.filePath).toContainText('UserRepository.java строка 42');
    await expect(detail.whatWrong).toContainText('SQL');
    await expect(detail.code).toContainText('executeQuery');
    await expect(detail.badges).toContainText('CRITICAL');
    await expect(detail.diff.locator('.diff-line.removed')).toHaveCount(2);
    await expect(detail.diff.locator('.diff-line.added')).toHaveCount(3);

    await expect(detail.prevButton).toBeDisabled();
    await expect(detail.nextButton).toBeEnabled();

    await detail.nextButton.click();
    await expect(detail.title).toContainText('SEC-001');
    await expect(detail.prevButton).toBeEnabled();

    // Последнее замечание: «Следующее» должно быть недоступно
    for (let index = 0; index < 4; index += 1) {
      await detail.nextButton.click();
    }
    await expect(detail.title).toContainText('MNT-001');
    await expect(detail.nextButton).toBeDisabled();

    await detail.prevButton.click();
    await expect(detail.title).toContainText('REL-004');

    await detail.backToReport.click();
    await expect(app.reportView).toBeVisible();
    await expect(report.rows).toHaveCount(6);
  });

  // Ниже — известные дефекты frontend. Тесты описывают ожидаемое поведение и сейчас
  // падают, поэтому помечены test.fail (в list-репорте — «x», а не зелёный passed).
  // После исправления снимите test.fail. Список — в tests/README.md.
  test.fail('E2E-REPORT-07: фильтр по категории оставляет замечания выбранной категории', async ({
    reportReady, report,
  }) => {
    await report.filterByCategory('Надёжность');

    await expect(report.rows).toHaveCount(1);
    await expect(report.rows.first()).toContainText('REL-004');
  });

  test.fail('E2E-REPORT-08: в фильтре по правилу есть правила из отчёта', async ({
    reportReady, report,
  }) => {
    // Сейчас в select только «Все»: список правил не заполняется
    await expect(report.ruleFilter.locator('option[value="SEC-002"]')).toHaveCount(1, { timeout: 3_000 });
  });

  test.fail('E2E-REPORT-09: «Скачать SARIF» отдаёт файл отчёта', async ({
    reportReady, report, page,
  }) => {
    // Сейчас у кнопки нет обработчика: скачивание не начинается
    const [download] = await Promise.all([
      page.waitForEvent('download', { timeout: 5_000 }),
      report.exportSarifButton.click(),
    ]);

    expect(download.suggestedFilename()).toBe('report.sarif');
  });
});
