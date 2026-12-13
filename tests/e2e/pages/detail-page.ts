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
  /** Блок «Оценка замечания» (#116) */
  readonly feedbackBox: Locator;
  readonly falsePositiveButton: Locator;
  readonly fixedButton: Locator;
  readonly clearFeedbackButton: Locator;
  readonly feedbackStatus: Locator;
  readonly feedbackComment: Locator;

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
    this.feedbackBox = page.locator('#sidebar-feedback');
    this.falsePositiveButton = page.locator('#false-positive-btn');
    this.fixedButton = page.locator('#mark-fixed-btn');
    this.clearFeedbackButton = page.locator('#feedback-clear-btn');
    this.feedbackStatus = page.locator('#sidebar-feedback-status');
    this.feedbackComment = page.locator('#sidebar-feedback-comment');
  }
}
