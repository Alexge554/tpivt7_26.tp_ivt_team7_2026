import { expect, Locator, Page, Response } from '@playwright/test';
import { config } from '../../shared/config';

/** Шапка: вход/профиль, меню пользователя, навигация. */
export class Header {
  readonly page: Page;
  readonly guestLoginButton: Locator;
  readonly userLogin: Locator;
  readonly userWrapper: Locator;
  readonly userDropdownButton: Locator;
  readonly userDropdown: Locator;
  readonly logoutButton: Locator;
  readonly projectsWrapper: Locator;
  readonly navNewCheck: Locator;
  readonly navRules: Locator;

  constructor(page: Page) {
    this.page = page;
    this.guestLoginButton = page.locator('#guest-login-btn');
    this.userLogin = page.locator('#user-github-login');
    this.userWrapper = page.locator('#user-dropdown-wrapper');
    this.userDropdownButton = page.locator('#user-dropdown-btn');
    this.userDropdown = page.locator('#user-dropdown');
    this.logoutButton = page.locator('#logout-btn');
    this.projectsWrapper = page.locator('#projects-dropdown-wrapper');
    this.navNewCheck = page.locator('#nav-new-check');
    this.navRules = page.locator('#nav-rules');
  }

  async openUserMenu(): Promise<void> {
    await this.userDropdownButton.click();
    await expect(this.userDropdown).toBeVisible();
  }

  /**
   * Выход через меню профиля. Возвращает ответ POST /auth/logout:
   * frontend отправляет CSRF-токен, полученный при старте, и ждёт 204.
   */
  async logout(): Promise<Response> {
    const logoutResponse = this.page.waitForResponse(
      (response) => response.url() === `${config.apiUrl}/auth/logout` && response.request().method() === 'POST',
      { timeout: 15_000 },
    );

    await this.openUserMenu();
    await this.logoutButton.click();

    return logoutResponse;
  }
}
