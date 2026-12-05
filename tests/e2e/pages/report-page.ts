import { readFile } from 'node:fs/promises';
import { Locator, Page } from '@playwright/test';

export type Severity = 'CRITICAL' | 'HIGH' | 'MEDIUM' | 'LOW' | 'INFO';
export type StatKind = 'total' | 'critical' | 'high' | 'medium' | 'low' | 'info';

/** Экран «Отчёт»: плашка пропущенных правил, фильтры, таблица замечаний, экспорт. */
export class ReportPage {
  readonly page: Page;
  readonly rows: Locator;
  readonly countLabel: Locator;
  readonly warningBanner: Locator;
  readonly severityFilter: Locator;
  readonly severityOptions: Locator;
  readonly categoryFilter: Locator;
  readonly ruleFilter: Locator;
  readonly pathFilter: Locator;
  readonly resetFiltersButton: Locator;
  readonly exportJsonButton: Locator;
  readonly exportSarifButton: Locator;

  constructor(page: Page) {
    this.page = page;
    this.rows = page.locator('#report-table-body tr');
    this.countLabel = page.locator('#showing-count-label');
    this.warningBanner = page.locator('#report-warning-banner');
    this.severityFilter = page.locator('#filter-severity');
    this.severityOptions = page.locator('#filter-severity-menu input[data-severity]');
    this.categoryFilter = page.locator('#filter-category');
    this.ruleFilter = page.locator('#filter-rule');
    this.pathFilter = page.locator('#filter-path-input');
    this.resetFiltersButton = page.locator('#reset-filters-btn');
    this.exportJsonButton = page.locator('#export-json-btn');
    this.exportSarifButton = page.locator('#export-sarif-btn');
  }

  row(ruleCode: string): Locator {
    return this.rows.filter({ hasText: ruleCode });
  }

  stat(kind: StatKind): Locator {
    return this.page.locator(`.stat-card.${kind} .stat-num`);
  }

  async filterBySeverity(...severities: Severity[]): Promise<void> {
    await this.severityFilter.click();
    for (const option of await this.severityOptions.all()) {
      const severity = await option.getAttribute('data-severity');
      await option.setChecked(severities.some(selected => selected === severity));
    }
    await this.severityOptions.first().press('Escape');
  }

  async filterByCategory(category: string): Promise<void> {
    await this.categoryFilter.selectOption(category);
  }

  async filterByPath(part: string): Promise<void> {
    await this.pathFilter.fill(part);
  }

  async resetFilters(): Promise<void> {
    await this.resetFiltersButton.click();
  }

  async openIssue(ruleCode: string): Promise<void> {
    await this.row(ruleCode).click();
  }

  /** Скачивание JSON-отчёта: содержимое фактически сформированного файла. */
  async downloadJson(): Promise<{ filename: string; body: unknown }> {
    const [download] = await Promise.all([
      this.page.waitForEvent('download'),
      this.exportJsonButton.click(),
    ]);

    const path = await download.path();
    if (!path) {
      throw new Error('[e2e] браузер не сохранил файл отчёта на диск');
    }

    return { filename: download.suggestedFilename(), body: JSON.parse(await readFile(path, 'utf8')) };
  }
}
