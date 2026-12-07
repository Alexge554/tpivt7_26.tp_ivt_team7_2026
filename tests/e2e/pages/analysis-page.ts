import { expect, Locator, Page } from '@playwright/test';

/**
 * Экран «Анализ» (#/analyses/:id): панель «Идёт анализ», прогресс, отмена,
 * состояния «Отменён» и «Анализ не выполнен».
 */
export class AnalysisPage {
  readonly page: Page;
  readonly view: Locator;
  readonly subtitle: Locator;
  readonly statusTitle: Locator;
  readonly stageTitle: Locator;
  readonly filesCount: Locator;
  readonly notice: Locator;
  readonly cancelButton: Locator;
  readonly newCheckButton: Locator;
  readonly restartButton: Locator;
  readonly cancelDialog: Locator;
  readonly confirmCancel: Locator;
  readonly dismissCancel: Locator;

  constructor(page: Page) {
    this.page = page;
    this.view = page.locator('#view-analysis');
    this.subtitle = page.locator('#analysis-subtitle');
    this.statusTitle = page.locator('#analysis-status-title');
    this.stageTitle = page.locator('#current-stage-title');
    this.filesCount = page.locator('#progress-files-count');
    this.notice = page.locator('#analysis-notice');
    this.cancelButton = page.locator('#cancel-analysis-btn');
    this.newCheckButton = page.locator('#analysis-new-check-btn');
    this.restartButton = page.locator('#analysis-restart-btn');
    this.cancelDialog = page.locator('#cancel-analysis-dialog');
    this.confirmCancel = page.locator('#cancel-analysis-confirm');
    this.dismissCancel = page.locator('#cancel-analysis-dismiss');
  }

  /** Открыть страницу анализа по id (приложение поднимет сессию и маршрут #/analyses/:id). */
  async open(analysisId: string): Promise<void> {
    await this.page.goto(`/#/analyses/${analysisId}`);
    await expect(this.view).toBeVisible();
  }
}
