import { config } from '../../shared/config';
import {
  buildLoginPayload, DIFFERENT_PASSWORD, INVALID_LOGINS, loginOfLength, VALID_PASSWORD,
} from '../../shared/test-data';
import { expect, test } from '../fixtures';

const { limits } = config;
// TODO: заменить на реальный путь из контракта
const LOGIN = '/auth/login';

test.describe('API: Авторизация пользователя', () => {
  test.skip(!config.backendReady, 'Бэкенд не готов (BACKEND_READY=false)');

  test.describe('Позитивные сценарии', () => {
    test('TC-AUTH-01: успешный вход с корректными логином и паролем', async ({ api, users }) => {
      const creds = await users.create();
      const res = await api.sendPost(LOGIN, buildLoginPayload(creds));
      expect(res.status, `тело ответа: ${JSON.stringify(res.data)}`).toBe(200);
      // TODO: по контракту проверить поля успешного ответа (например, token/sessionId/user)
    });
  });

  test.describe('Негативные сценарии', () => {
    test('TC-AUTH-02: неверный пароль', async ({ api, users }) => {
      const creds = await users.create();
      const res = await api.sendPost(LOGIN, buildLoginPayload({ ...creds, password: DIFFERENT_PASSWORD }));
      expect(res.status, `тело ответа: ${JSON.stringify(res.data)}`).toBe(401);
      // TODO: сверить с форматом ошибки по контракту
      expect(JSON.stringify(res.data)).toContain('Неверный логин или пароль');
    });

    test('TC-AUTH-03: несуществующий пользователь', async ({ api }) => {
      const res = await api.sendPost(LOGIN, buildLoginPayload({ login: 'nouser_autotest', password: VALID_PASSWORD }));
      expect(res.status, `тело ответа: ${JSON.stringify(res.data)}`).toBe(401);
      // TODO: сверить с форматом ошибки по контракту
      expect(JSON.stringify(res.data)).toContain('Неверный логин или пароль');
    });

    test('TC-AUTH-04: пустые поля логина и пароля', async ({ api }) => {
      const res = await api.sendPost(LOGIN, buildLoginPayload({ login: '', password: '' }));
      expect(res.status, `тело ответа: ${JSON.stringify(res.data)}`).toBe(400);
    });

    test('TC-AUTH-05: пустое поле логина', async ({ api }) => {
      const res = await api.sendPost(LOGIN, buildLoginPayload({ login: '', password: VALID_PASSWORD }));
      expect(res.status, `тело ответа: ${JSON.stringify(res.data)}`).toBe(400);
    });

    test('TC-AUTH-06: пустое поле пароля', async ({ api, users }) => {
      const creds = await users.create();
      const res = await api.sendPost(LOGIN, buildLoginPayload({ login: creds.login, password: '' }));
      expect(res.status, `тело ответа: ${JSON.stringify(res.data)}`).toBe(400);
    });
  });

  test.describe('Формат логина GitHub', () => {
    for (const { itName, login } of INVALID_LOGINS) {
      test(itName, async ({ api }) => {
        const res = await api.sendPost(LOGIN, buildLoginPayload({ login, password: VALID_PASSWORD }));
        expect(res.status, `тело ответа: ${JSON.stringify(res.data)}`).toBe(401);
      });
    }
  });

  test.describe('Граничные значения длины логина', () => {
    test('TC-AUTH-14: логин минимальной длины', async ({ api, users }) => {
      // Логин минимальной длины: создаём пользователя с таким логином и пробуем войти
      const login = loginOfLength(limits.login.min);
      await users.remove(login);
      const creds = await users.create({ login });
      const res = await api.sendPost(LOGIN, buildLoginPayload(creds));
      expect(res.status, `тело ответа: ${JSON.stringify(res.data)}`).toBe(200);
    });

    test('TC-AUTH-16: логин min-1', async ({ api }) => {
      const res = await api.sendPost(LOGIN, buildLoginPayload({
        login: loginOfLength(limits.login.min - 1),
        password: VALID_PASSWORD,
      }));
      expect(res.status, `тело ответа: ${JSON.stringify(res.data)}`).toBe(401);
    });

    test('TC-AUTH-17: логин max+1', async ({ api }) => {
      const res = await api.sendPost(LOGIN, buildLoginPayload({
        login: loginOfLength(limits.login.max + 1),
        password: VALID_PASSWORD,
      }));
      expect(res.status, `тело ответа: ${JSON.stringify(res.data)}`).toBe(401);
    });
  });
});