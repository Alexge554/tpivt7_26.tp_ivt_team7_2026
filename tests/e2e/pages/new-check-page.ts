import { expect, Locator, Page } from '@playwright/test';

export type RuleCategory = 'Security' | 'Reliability' | 'Performance' | 'Maintainability' | 'Accessibility';

/** Экран «Новая проверка»: проект, Pull Request, категории правил и запуск. */
export class NewCheckPage {
  readonly page: Page;
  readonly guestBanner: Locator;
  readonly projectSelectCard: Locator;
  readonly projectSelect: Locator;
  readonly prSelect: Locator;
  readonly startCheckButton: Locator;
  readonly totalRulesBadge: Locator;
  /** Блок «Файлы Pull Request» */
  readonly prFilesCard: Locator;
  readonly prFilesRows: Locator;
  readonly prFilesSummary: Locator;
  readonly prFilesError: Locator;
  readonly prFilesRetry: Locator;
  readonly prFilesNothing: Locator;
  readonly prFilesMore: Locator;
  readonly launchHint: Locator;

  constructor(page: Page) {
    this.page = page;
    this.guestBanner = page.locator('#guest-banner');
    this.projectSelectCard = page.locator('#project-pr-card');
    this.projectSelect = page.locator('#project-select');
    this.prSelect = page.locator('#pr-select');
    this.startCheckButton = page.locator('#start-check-btn');
    this.totalRulesBadge = page.locator('#total-rules-badge');
    this.prFilesCard = page.locator('#pr-files-card');
    this.prFilesRows = page.locator('#pr-files-list .file-list-item');
    this.prFilesSummary = page.locator('#pr-files-summary');
    this.prFilesError = page.locator('#pr-files-error');
    this.prFilesRetry = page.locator('#pr-files-retry-btn');
    this.prFilesNothing = page.locator('#pr-files-nothing');
    this.prFilesMore = page.locator('#pr-files-more-btn');
    this.launchHint = page.locator('#no-files-hint');
  }

  async selectPullRequest(project: string, number: string): Promise<void> {
    await this.projectSelect.selectOption(project);
    await expect(this.prSelect).toBeEnabled();
    await this.prSelect.selectOption(number);
  }

  async start(): Promise<void> {
    await this.startCheckButton.click();
  }

  /** Категории появляются после загрузки настроек; аккордеон изначально закрыт. */
  async openGroup(category: RuleCategory): Promise<void> {
    const group = this.page.locator(`#categories-list .accordion-item[data-category="${category}"]`);
    await group.locator('.arrow').click();
    await expect(group).toHaveClass(/open/);
  }
}
