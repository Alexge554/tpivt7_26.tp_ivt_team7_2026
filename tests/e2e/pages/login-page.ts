import { Locator, Page } from '@playwright/test';
import { Credentials } from '../../shared/test-data';

/**
 * Форма «Авторизация» в модальном окне.
 * Нужна в регистрации как точка входа в окно и для проверки входа с созданными данными (TC-REG-02).
 */
export class LoginPage {
  readonly view: Locator;
  readonly login: Locator;
  readonly password: Locator;
  readonly submitButton: Locator;
  private readonly guestLoginButton: Locator;

  constructor(page: Page) {
    this.view = page.locator('#view-login');
    this.login = page.locator('#login-user');
    this.password = page.locator('#login-pass');
    this.submitButton = page.locator('#form-login button[type="submit"]');
    this.guestLoginButton = page.locator('#guest-login-btn');
  }

  async open(): Promise<void> {
    await this.guestLoginButton.click();
  }

  async signIn(credentials: Credentials): Promise<void> {
    await this.login.fill(credentials.login);
    await this.password.fill(credentials.password);
    await this.submitButton.click();
  }

  /** Сработала нативная валидация обязательного поля (атрибут required) */
  async isEmptyInvalid(field: Locator): Promise<boolean> {
    return field.evaluate((el) => (el as HTMLInputElement).validity.valueMissing);
  }
}