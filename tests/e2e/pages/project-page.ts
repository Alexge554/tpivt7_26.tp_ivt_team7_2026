import { Locator, Page } from '@playwright/test';

/** Страница проекта: раздел «Подавленные замечания» (#117). */
export class ProjectPage {
  readonly page: Page;
  readonly title: Locator;
  readonly rows: Locator;
  readonly ruleFilter: Locator;
  readonly fileFilter: Locator;
  readonly count: Locator;
  readonly empty: Locator;
  readonly status: Locator;

  constructor(page: Page) {
    this.page = page;
    this.title = page.locator('#project-title');
    this.rows = page.locator('#suppressions-body tr');
    this.ruleFilter = page.locator('#suppressions-rule');
    this.fileFilter = page.locator('#suppressions-file');
    this.count = page.locator('#suppressions-count');
    this.empty = page.locator('#suppressions-empty');
    this.status = page.locator('#suppressions-status');
  }

  returnButton(file: string): Locator {
    return this.rows.filter({ hasText: file }).getByRole('button', { name: 'Вернуть' });
  }
}
