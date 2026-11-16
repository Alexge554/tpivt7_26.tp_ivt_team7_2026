import { Locator, Page, Response } from '@playwright/test';
import { config } from '../../shared/config';

/** Шапка: вход/профиль, меню пользователя, навигация. */
export class Header {
  readonly page: Page;
  readonly guestLoginButton: Locator;
  readonly userLogin: Locator;
  readonly userWrapper: Locator;
  readonly logoutButton: Locator;
  readonly projectsWrapper: Locator;
  readonly navNewCheck: Locator;
  readonly navRules: Locator;

  constructor(page: Page) {
    this.page = page;
    this.guestLoginButton = page.locator('#guest-login-btn');
    this.userLogin = page.locator('#user-github-login');
    this.userWrapper = page.locator('#user-dropdown-wrapper');
    this.logoutButton = page.locator('#logout-btn');
    this.projectsWrapper = page.locator('#projects-dropdown-wrapper');
    this.navNewCheck = page.locator('#nav-new-check');
    this.navRules = page.locator('#nav-rules');
  }

  /**
   * Выход кнопкой в шапке. Возвращает ответ POST /auth/logout:
   * frontend отправляет CSRF-токен, полученный при старте, и ждёт 204.
   */
  async logout(): Promise<Response> {
    const [logoutResponse] = await Promise.all([this.page.waitForResponse(
      (response) => response.url() === `${config.apiUrl}/auth/logout` && response.request().method() === 'POST',
      { timeout: 15_000 },
    ), this.logoutButton.click()]);

    return logoutResponse;
  }
}
