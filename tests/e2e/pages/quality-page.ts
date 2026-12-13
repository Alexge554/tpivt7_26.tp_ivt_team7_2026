import { Locator, Page } from '@playwright/test';

/** Страница «Качество правил» (#122): таблица правил, динамика и очередь разбора. */
export class QualityPage {
  readonly page: Page;
  readonly navLink: Locator;
  readonly denied: Locator;
  readonly ruleRows: Locator;
  readonly category: Locator;
  readonly trendTitle: Locator;
  readonly bars: Locator;
  readonly queueCards: Locator;
  readonly queueStatus: Locator;
  readonly exportStatus: Locator;
  readonly exportRules: Locator;
  readonly exportFeedback: Locator;

  constructor(page: Page) {
    this.page = page;
    this.navLink = page.locator('#nav-quality');
    this.denied = page.locator('#quality-denied');
    this.ruleRows = page.locator('#quality-rules-body tr');
    this.category = page.locator('#quality-category');
    this.trendTitle = page.locator('#quality-trend-title');
    this.bars = page.locator('.quality-bar');
    this.queueCards = page.locator('.quality-card');
    this.queueStatus = page.locator('#quality-queue-status');
    this.exportStatus = page.locator('#quality-export-status');
    this.exportRules = page.locator('#quality-export-rules');
    this.exportFeedback = page.locator('#quality-export-feedback');
  }

  sortBy(column: string): Promise<void> {
    return this.page.locator(`#quality-rules-head button[data-sort="${column}"]`).click();
  }
}
