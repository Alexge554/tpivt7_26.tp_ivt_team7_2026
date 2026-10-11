import { config } from '../../shared/config';
import {
  buildRegisterPayload, DIFFERENT_PASSWORD, INVALID_LOGINS, loginOfLength, passwordOfLength, VALID_PASSWORD,
} from '../../shared/test-data';
import { expect, test } from '../fixtures';

const { limits } = config;

test.describe('E2E: Регистрация. Не зависят от бэкенда', () => {
  test.beforeEach(async ({ registerPage }) => {
    await registerPage.open();
  });

  // Проверяем нативную валидацию (required). Если auth.js перейдёт на свою, поправить в register-page.ts
  test('TC-REG-03: пустое поле «Логин GitHub»', async ({ registerPage }) => {
    await registerPage.fill({ password: VALID_PASSWORD, passwordConfirm: VALID_PASSWORD });
    await registerPage.submit();
    expect(await registerPage.isEmptyInvalid(registerPage.login)).toBe(true);
    await expect(registerPage.view).toBeVisible();
  });

  test('TC-REG-04: пустое поле «Пароль»', async ({ registerPage }) => {
    await registerPage.fill({ login: buildRegisterPayload().login, passwordConfirm: VALID_PASSWORD });
    await registerPage.submit();
    expect(await registerPage.isEmptyInvalid(registerPage.password)).toBe(true);
    await expect(registerPage.view).toBeVisible();
  });

  test('TC-REG-05: пустое поле «Повторите пароль»', async ({ registerPage }) => {
    await registerPage.fill({ login: buildRegisterPayload().login, password: VALID_PASSWORD });
    await registerPage.submit();
    expect(await registerPage.isEmptyInvalid(registerPage.passwordConfirm)).toBe(true);
    await expect(registerPage.view).toBeVisible();
  });

  test('TC-REG-24: пароль скрыт при вводе в обоих полях', async ({ registerPage }) => {
    await registerPage.fill({ password: VALID_PASSWORD, passwordConfirm: VALID_PASSWORD });
    await expect(registerPage.password).toHaveAttribute('type', 'password');
    await expect(registerPage.passwordConfirm).toHaveAttribute('type', 'password');
  });
});

test.describe('E2E: Регистрация. Нужен бэкенд', () => {
  test.skip(!config.backendReady, 'Бэкенд не готов (BACKEND_READY=false)');

  test.beforeEach(async ({ registerPage }) => {
    await registerPage.open();
  });

  test('TC-REG-01: успешная регистрация с корректными данными', async ({ registerPage, header, users }) => {
    const payload = buildRegisterPayload();
    await registerPage.register(payload);
    users.track(payload.login);
    // TODO: сверить с реализацией: сейчас auth.js после регистрации показывает alert и
    // переводит на форму входа, НЕ авторизуя пользователя, поэтому этот assert упадёт,
    // когда бэкенд включат. Нужно решение: авторизовать сразу или переписать ожидание теста.
    await expect(header.userLogin).toHaveText(payload.login);
  });

  test('TC-REG-02: вход с данными, созданными при регистрации', async ({ page, loginPage, header, users }) => {
    const creds = await users.create();
    await page.reload();
    await loginPage.open();
    await loginPage.signIn(creds);
    await expect(header.userLogin).toHaveText(creds.login);
  });

  test.describe('Формат логина GitHub', () => {
    for (const { itName, login } of INVALID_LOGINS) {
      test(itName, async ({ registerPage }) => {
        await registerPage.register(buildRegisterPayload({ login }));
        await expect(registerPage.errorMessage).toBeVisible();
        await expect(registerPage.view).toBeVisible();
      });
    }
  });

  test('TC-REG-10: занятый логин', async ({ registerPage, users }) => {
    const existing = await users.create();
    await registerPage.register(buildRegisterPayload({ login: existing.login }));
    await expect(registerPage.errorMessage).toContainText('Логин уже занят');
  });

  test.describe('Пароль', () => {
    test('TC-REG-11: пароль и подтверждение не совпадают', async ({ registerPage }) => {
      await registerPage.register(buildRegisterPayload({ passwordConfirm: DIFFERENT_PASSWORD }));
      await expect(registerPage.errorMessage).toContainText('Пароли не совпадают');
    });

    test('TC-REG-12: слишком короткий пароль', async ({ registerPage }) => {
      const pwd = passwordOfLength(limits.password.min - 1);
      await registerPage.register(buildRegisterPayload({ password: pwd, passwordConfirm: pwd }));
      await expect(registerPage.errorMessage).toBeVisible();
    });

    test('TC-REG-13: пароль не соответствует требованиям валидации', async ({ registerPage }) => {
      await registerPage.register(buildRegisterPayload({ password: '123', passwordConfirm: '123' }));
      await expect(registerPage.errorMessage).toBeVisible();
    });
  });

  test.describe('Граничные значения', () => {
    test('TC-REG-14: логин минимальной длины', async ({ registerPage, header, users }) => {
      const payload = buildRegisterPayload();
      payload.login = payload.login.slice(0, limits.login.min);
      await registerPage.register(payload);
      users.track(payload.login);
      // TODO: сверить с реализацией — см. комментарий в TC-REG-01 (auth.js не авторизует после регистрации)
      await expect(header.userLogin).toHaveText(payload.login);
    });

    test('TC-REG-15: логин максимальной длины', async ({ registerPage, header, users }) => {
      const payload = buildRegisterPayload();
      payload.login = payload.login.padEnd(limits.login.max, 'x');
      await registerPage.register(payload);
      users.track(payload.login);
      // Полное значение логина: частичное совпадение скрыло бы дефект отображения
      await expect(header.userLogin).toHaveText(payload.login);
    });

    test('TC-REG-16: логин min-1', async ({ registerPage }) => {
      await registerPage.register(buildRegisterPayload({ login: loginOfLength(limits.login.min - 1) }));
      await expect(registerPage.errorMessage).toBeVisible();
    });

    test('TC-REG-17: логин max+1', async ({ registerPage }) => {
      await registerPage.register(buildRegisterPayload({ login: loginOfLength(limits.login.max + 1) }));
      await expect(registerPage.errorMessage).toBeVisible();
    });

    test('TC-REG-19: пароль минимальной длины', async ({ registerPage, header, users }) => {
      const pwd = passwordOfLength(limits.password.min);
      const payload = buildRegisterPayload({ password: pwd, passwordConfirm: pwd });
      await registerPage.register(payload);
      users.track(payload.login);
      // TODO: сверить с реализацией — см. комментарий в TC-REG-01 (auth.js не авторизует после регистрации)
      await expect(header.userLogin).toHaveText(payload.login);
    });

    test('TC-REG-20: пароль максимальной длины', async ({ registerPage, header, users }) => {
      const pwd = passwordOfLength(limits.password.max);
      const payload = buildRegisterPayload({ password: pwd, passwordConfirm: pwd });
      await registerPage.register(payload);
      users.track(payload.login);
      // TODO: сверить с реализацией — см. комментарий в TC-REG-01 (auth.js не авторизует после регистрации)
      await expect(header.userLogin).toHaveText(payload.login);
    });

    test('TC-REG-21: пароль min-1', async ({ registerPage }) => {
      const pwd = passwordOfLength(limits.password.min - 1);
      await registerPage.register(buildRegisterPayload({ password: pwd, passwordConfirm: pwd }));
      await expect(registerPage.errorMessage).toBeVisible();
    });

    test('TC-REG-22: пароль max+1', async ({ registerPage }) => {
      const pwd = passwordOfLength(limits.password.max + 1);
      await registerPage.register(buildRegisterPayload({ password: pwd, passwordConfirm: pwd }));
      await expect(registerPage.errorMessage).toBeVisible();
    });
  });

  test('TC-REG-25: повторная отправка формы регистрации', async ({ page, registerPage, header, users }) => {
    const payload = buildRegisterPayload();
    await registerPage.register(payload);
    users.track(payload.login);
    // TODO: сверить с реализацией — см. комментарий в TC-REG-01 (auth.js не авторизует после регистрации)
    await expect(header.userLogin).toHaveText(payload.login);

    await page.goBack();
    await page.goForward();
    // TODO: по факту поведения приложения: ошибка «логин уже занят» или редирект. Дубликат проверяем через API/БД
    await expect(header.userLogin).toBeVisible();
  });
});
