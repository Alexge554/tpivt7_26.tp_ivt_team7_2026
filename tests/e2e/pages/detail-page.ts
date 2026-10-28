import { Locator, Page } from '@playwright/test';

/** Экран «Замечание»: код, объяснение, diff и переход к соседним замечаниям. */
export class DetailPage {
  readonly page: Page;
  readonly title: Locator;
  readonly filePath: Locator;
  readonly whatWrong: Locator;
  readonly howFix: Locator;
  readonly code: Locator;
  readonly diff: Locator;
  readonly badges: Locator;
  readonly prevButton: Locator;
  readonly nextButton: Locator;
  readonly backToReport: Locator;

  constructor(page: Page) {
    this.page = page;
    this.title = page.locator('#detail-title');
    this.filePath = page.locator('#detail-file-path');
    this.whatWrong = page.locator('#detail-what-wrong');
    this.howFix = page.locator('#detail-how-fix');
    this.code = page.locator('#detail-code-snippet');
    this.diff = page.locator('#detail-diff-viewer');
    this.badges = page.locator('#detail-badges');
    this.prevButton = page.locator('#prev-issue-btn');
    this.nextButton = page.locator('#next-issue-btn');
    this.backToReport = page.locator('#detail-back-to-report');
  }
}
