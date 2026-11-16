import { Locator, Page } from '@playwright/test';

/** Боковая панель замечания: код, объяснение и переход к соседним замечаниям. */
export class DetailPage {
  readonly page: Page;
  readonly title: Locator;
  readonly filePath: Locator;
  readonly whatWrong: Locator;
  readonly howFix: Locator;
  readonly code: Locator;
  readonly badges: Locator;
  readonly prevButton: Locator;
  readonly nextButton: Locator;
  readonly backToReport: Locator;

  constructor(page: Page) {
    this.page = page;
    this.title = page.locator('#sidebar-title');
    this.filePath = page.locator('#sidebar-file-path');
    this.whatWrong = page.locator('#sidebar-what-wrong');
    this.howFix = page.locator('#sidebar-how-fix');
    this.code = page.locator('#sidebar-code');
    this.badges = page.locator('#sidebar-badges');
    this.prevButton = page.locator('#sidebar-prev');
    this.nextButton = page.locator('#sidebar-next');
    this.backToReport = page.locator('#sidebar-close');
  }
}
