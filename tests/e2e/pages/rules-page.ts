import { Locator, Page } from '@playwright/test';

/** Каталог и карточка правила; данные и ожидания задаются в спеках. */
export class RulesPage {
  readonly catalog: Locator;
  readonly detail: Locator;
  readonly rows: Locator;
  readonly search: Locator;
  readonly count: Locator;
  readonly empty: Locator;

  constructor(readonly page: Page) {
    this.catalog = page.locator('#view-rules-catalog');
    this.detail = page.locator('#view-rule-detail');
    this.rows = this.catalog.locator('tr[data-rule]');
    this.search = page.locator('#catalog-search');
    this.count = page.locator('#catalog-count');
    this.empty = page.locator('#catalog-empty');
  }

  async open() { await this.page.locator('#nav-rules').click(); }
  async openRule(id: string) {
    await this.rows.locator(`.catalog-name a[href="#/rules/${id}"]`).click();
  }
  /** Значок статуса выполнения в строке каталога. */
  status(id: string): Locator {
    return this.catalog.locator(`tr[data-rule="${id}"] .rule-status`);
  }
  async back() { await this.page.locator('#rule-detail-back-btn').click(); }
  async filter(kind: 'type' | 'category' | 'status' | 'platform', value: string) {
    await this.page.locator(`#catalog-${kind}`).selectOption(value);
  }
}
