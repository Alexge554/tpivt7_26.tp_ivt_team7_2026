import { Locator, Page } from '@playwright/test';

/** Шапка сайта: кнопка «Войти» для гостя и логин пользователя после входа */
export class Header {
  readonly guestLoginButton: Locator;
  readonly userLogin: Locator;

  constructor(page: Page) {
    this.guestLoginButton = page.locator('#guest-login-btn');
    this.userLogin = page.locator('#user-github-login');
  }
}
