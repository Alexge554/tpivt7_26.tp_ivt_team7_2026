import { config } from '../../shared/config';
import {
  buildLoginPayload, DIFFERENT_PASSWORD, VALID_PASSWORD,
} from '../../shared/test-data';
import { expect, test } from '../fixtures';

test.describe('E2E: Авторизация. Не зависят от бэкенда', () => {
  test.beforeEach(async ({ loginPage }) => {
    await loginPage.open();
  });

  test('TC-AUTH-04: пустые поля логина и пароля — нативная валидация', async ({ loginPage }) => {
    await loginPage.submitButton.click();
    expect(await loginPage.isEmptyInvalid(loginPage.login)).toBe(true);
    expect(await loginPage.isEmptyInvalid(loginPage.password)).toBe(true);
    await expect(loginPage.view).toBeVisible();
  });

  test('TC-AUTH-05: пустое поле логина — нативная валидация', async ({ loginPage }) => {
    await loginPage.password.fill(VALID_PASSWORD);
    await loginPage.submitButton.click();
    expect(await loginPage.isEmptyInvalid(loginPage.login)).toBe(true);
    await expect(loginPage.view).toBeVisible();
  });

  test('TC-AUTH-06: пустое поле пароля — нативная валидация', async ({ loginPage }) => {
    await loginPage.login.fill(buildLoginPayload().login);
    await loginPage.submitButton.click();
    expect(await loginPage.isEmptyInvalid(loginPage.password)).toBe(true);
    await expect(loginPage.view).toBeVisible();
  });

  test('TC-AUTH-08: пароль скрыт при вводе', async ({ loginPage }) => {
    await loginPage.password.fill(VALID_PASSWORD);
    await expect(loginPage.password).toHaveAttribute('type', 'password');
  });
});

test.describe('E2E: Авторизация. Нужен бэкенд', () => {
  test.skip(!config.backendReady, 'Бэкенд не готов (BACKEND_READY=false)');

  test.beforeEach(async ({ loginPage }) => {
    await loginPage.open();
  });

  test('TC-AUTH-01: успешный вход с корректными логином и паролем', async ({ loginPage, header, users }) => {
    const creds = await users.create();
    await loginPage.signIn(creds);
    await expect(header.userLogin).toHaveText(creds.login);
    // TODO: сверить с реализацией — закрывается ли модалка после входа
    await expect(loginPage.view).toBeHidden();
  });

  test('TC-AUTH-02: неверный пароль', async ({ loginPage, header, users }) => {
    const creds = await users.create();
    await loginPage.signIn({ login: creds.login, password: DIFFERENT_PASSWORD });
    // TODO: сверить с реализацией — alert или inline-блок ошибки
    await expect(header.guestLoginButton).toBeVisible();
    await expect(loginPage.view).toBeVisible();
  });

  test('TC-AUTH-03: несуществующий пользователь', async ({ loginPage, header }) => {
    await loginPage.signIn(buildLoginPayload({ login: 'nouser_autotest', password: VALID_PASSWORD }));
    await expect(header.guestLoginButton).toBeVisible();
    await expect(loginPage.view).toBeVisible();
  });

  test('TC-AUTH-07: доступ к защищённой странице без авторизации', async ({ page }) => {
    // TODO: заменить на реальный URL защищённой страницы из контракта
    await page.goto('/projects');
    await expect(page).toHaveURL(/\/login/);
  });
});