import { expect, Locator, Page } from '@playwright/test';

/** Файл для input[type=file]: содержимое задаём в памяти, диск не нужен. */
export interface UploadFile {
  name: string;
  mimeType: string;
  buffer: Buffer;
}

export type RuleGroupId =
  | 'sec-rules-list'
  | 'rel-rules-list'
  | 'perf-rules-list'
  | 'mnt-rules-list';

/** Экран «Новая проверка»: файлы, правила, LLM и запуск анализа. */
export class NewCheckPage {
  readonly page: Page;
  readonly guestBanner: Locator;
  readonly projectSelectCard: Locator;
  readonly fileInput: Locator;
  readonly browseFilesButton: Locator;
  readonly fileListContainer: Locator;
  readonly fileRows: Locator;
  readonly fileCount: Locator;
  readonly totalRulesBadge: Locator;
  readonly llmEnable: Locator;
  readonly llmConsent: Locator;
  readonly llmConsentBox: Locator;
  readonly startCheckButton: Locator;

  constructor(page: Page) {
    this.page = page;
    this.guestBanner = page.locator('#guest-banner');
    this.projectSelectCard = page.locator('#project-select-card');
    this.fileInput = page.locator('#file-input');
    this.browseFilesButton = page.locator('#browse-files-btn');
    this.fileListContainer = page.locator('#file-list-container');
    this.fileRows = page.locator('#file-list .file-row');
    this.fileCount = page.locator('#file-count-label');
    this.totalRulesBadge = page.locator('#total-rules-badge');
    this.llmEnable = page.locator('#llm-enable-check');
    this.llmConsent = page.locator('#llm-consent-check');
    this.llmConsentBox = page.locator('#llm-consent-box');
    this.startCheckButton = page.locator('#start-check-btn');
  }

  // --- Файлы ---

  async addFiles(files: UploadFile[]): Promise<void> {
    await this.fileInput.setInputFiles(files);
  }

  fileRow(name: string): Locator {
    return this.fileRows.filter({ hasText: name });
  }

  async removeFile(name: string): Promise<void> {
    await this.fileRow(name).locator('.file-remove-btn').click();
  }

  async start(): Promise<void> {
    await this.startCheckButton.click();
  }

  // --- Правила ---

  ruleGroup(listId: RuleGroupId): Locator {
    return this.page.locator('.accordion-item').filter({ has: this.page.locator(`#${listId}`) });
  }

  /** Аккордеон по умолчанию свёрнут: чекбоксы правил видны только после открытия. */
  async openGroup(listId: RuleGroupId): Promise<void> {
    const group = this.ruleGroup(listId);
    await group.locator('.accordion-toggle').click();
    await expect(group).toHaveClass(/open/);
  }

  ruleCheckbox(code: string): Locator {
    return this.page
      .locator('.accordion-item .rule-item')
      .filter({ has: this.page.locator('.rule-code', { hasText: code }) })
      .locator('input[type="checkbox"]');
  }

  groupActiveCount(listId: RuleGroupId): Locator {
    return this.ruleGroup(listId).locator('.active-count');
  }

  async setRule(code: string, enabled: boolean): Promise<void> {
    const checkbox = this.ruleCheckbox(code);
    if (enabled) {
      await checkbox.check();
    } else {
      await checkbox.uncheck();
    }
  }

  async toggleAll(listId: RuleGroupId, action: 'on' | 'off'): Promise<void> {
    await this.ruleGroup(listId).locator(`.btn-toggle-all[data-action="${action}"]`).click();
  }
}
