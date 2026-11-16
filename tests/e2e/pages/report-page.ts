import { readFile } from 'node:fs/promises';
import { Locator, Page } from '@playwright/test';

export type Severity = 'all' | 'CRITICAL' | 'HIGH' | 'MEDIUM' | 'LOW';
export type StatKind = 'total' | 'critical' | 'high' | 'medium' | 'low' | 'info';

/** Замечание в отчёте — ровно те поля, которые отдаёт текущий источник данных. */
export interface ReportIssue {
  id: number;
  severity: Exclude<Severity, 'all'>;
  rule: string;
  ruleTitle: string;
  file: string;
  line: number;
  category: string;
  llmVerified: boolean;
  llmConfidence: number;
  message: string;
  howFix: string;
}

/** Экран «Отчёт»: плашка пропущенных правил, фильтры, таблица замечаний, экспорт. */
export class ReportPage {
  readonly page: Page;
  readonly rows: Locator;
  readonly countLabel: Locator;
  readonly warningBanner: Locator;
  readonly severityFilter: Locator;
  readonly categoryFilter: Locator;
  readonly ruleFilter: Locator;
  readonly pathFilter: Locator;
  readonly llmOnlyFilter: Locator;
  readonly resetFiltersButton: Locator;
  readonly exportJsonButton: Locator;
  readonly exportSarifButton: Locator;

  constructor(page: Page) {
    this.page = page;
    this.rows = page.locator('#report-table-body tr');
    this.countLabel = page.locator('#showing-count-label');
    this.warningBanner = page.locator('#report-warning-banner');
    this.severityFilter = page.locator('#filter-severity');
    this.categoryFilter = page.locator('#filter-category');
    this.ruleFilter = page.locator('#filter-rule');
    this.pathFilter = page.locator('#filter-path-input');
    this.llmOnlyFilter = page.locator('#filter-llm-only');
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

  async filterBySeverity(severity: Severity): Promise<void> {
    await this.severityFilter.selectOption(severity);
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
  async downloadJson(): Promise<{ filename: string; issues: ReportIssue[] }> {
    const [download] = await Promise.all([
      this.page.waitForEvent('download'),
      this.exportJsonButton.click(),
    ]);

    const path = await download.path();
    if (!path) {
      throw new Error('[e2e] браузер не сохранил файл отчёта на диск');
    }

    const parsed: unknown = JSON.parse(await readFile(path, 'utf8'));
    if (!Array.isArray(parsed)) {
      throw new Error(`[e2e] JSON-отчёт должен быть массивом замечаний, получено: ${typeof parsed}`);
    }

    return { filename: download.suggestedFilename(), issues: parsed as ReportIssue[] };
  }
}
