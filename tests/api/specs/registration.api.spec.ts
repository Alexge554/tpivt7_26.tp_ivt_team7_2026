import { config } from '../../shared/config';
import {
  buildRegisterPayload, DIFFERENT_PASSWORD, INVALID_LOGINS, loginOfLength, passwordOfLength, uniqueLogin,
} from '../../shared/test-data';
import { expect, test } from '../fixtures';

const { limits } = config;
// TODO: заменить на реальный путь из контракта
const REGISTER = '/auth/register';

test.describe('API: Регистрация пользователя', () => {
  test.skip(!config.backendReady, 'Бэкенд не готов (BACKEND_READY=false)');

  test.describe('Позитивные сценарии', () => {
    test('TC-REG-01: успешная регистрация с корректными данными', async ({ api, users }) => {
      const payload = buildRegisterPayload();
      const res = await api.sendPost(REGISTER, payload);
      expect(res.status, `тело ответа: ${JSON.stringify(res.data)}`).toBe(201);
      users.track(payload.login);
      // TODO: по контракту проверить поля успешного ответа (например, id/логин/дата создания)
      // Хеширование пароля в БД через API не проверить: нужна проверка на уровне БД
    });

    test('TC-REG-02: вход с данными, созданными при регистрации', async ({ api, users }) => {
      const creds = await users.create();
      const res = await api.sendPost('/auth/login', creds);
      expect(res.status, `тело ответа: ${JSON.stringify(res.data)}`).toBe(200);
    });
  });

  test.describe('Пустые обязательные поля', () => {
    // Тело ответа в сообщении падения нужно, чтобы отличить нужный отказ от любого другого ответа с тем же статусом
    test('TC-REG-03: пустой логин', async ({ api }) => {
      const res = await api.sendPost(REGISTER, buildRegisterPayload({ login: '' }));
      expect(res.status, `тело ответа: ${JSON.stringify(res.data)}`).toBe(400);
    });

    test('TC-REG-04: пустой пароль', async ({ api }) => {
      const res = await api.sendPost(REGISTER, buildRegisterPayload({ password: '', passwordConfirm: 'ValidPass123!' }));
      expect(res.status, `тело ответа: ${JSON.stringify(res.data)}`).toBe(400);
    });

    test('TC-REG-05: пустое подтверждение пароля', async ({ api }) => {
      const res = await api.sendPost(REGISTER, buildRegisterPayload({ passwordConfirm: '' }));
      expect(res.status, `тело ответа: ${JSON.stringify(res.data)}`).toBe(400);
    });
  });

  test.describe('Формат логина GitHub', () => {
    for (const { itName, login } of INVALID_LOGINS) {
      test(itName, async ({ api }) => {
        const res = await api.sendPost(REGISTER, buildRegisterPayload({ login }));
        expect(res.status, `тело ответа: ${JSON.stringify(res.data)}`).toBe(400);
      });
    }
  });

  test('TC-REG-10: занятый логин', async ({ api, users }) => {
    const existing = await users.create();
    const res = await api.sendPost(REGISTER, buildRegisterPayload({ login: existing.login }));
    expect(res.status, `тело ответа: ${JSON.stringify(res.data)}`).toBe(409);
    // TODO: сверить с форматом ошибки по контракту: сейчас проверяем текст в любом месте тела,
    // когда известно точное поле (например, error.message) — проверять его
    expect(JSON.stringify(res.data)).toContain('Логин уже занят');
  });

  test.describe('Пароль', () => {
    test('TC-REG-11: пароль и подтверждение не совпадают', async ({ api }) => {
      const res = await api.sendPost(REGISTER, buildRegisterPayload({ passwordConfirm: DIFFERENT_PASSWORD }));
      expect(res.status, `тело ответа: ${JSON.stringify(res.data)}`).toBe(400);
      // TODO: сверить с форматом ошибки по контракту (см. TC-REG-10)
      expect(JSON.stringify(res.data)).toContain('Пароли не совпадают');
    });

    test('TC-REG-12: слишком короткий пароль', async ({ api }) => {
      const pwd = passwordOfLength(limits.password.min - 1);
      const res = await api.sendPost(REGISTER, buildRegisterPayload({ password: pwd, passwordConfirm: pwd }));
      expect(res.status, `тело ответа: ${JSON.stringify(res.data)}`).toBe(400);
    });

    test('TC-REG-13: пароль не соответствует требованиям валидации', async ({ api }) => {
      const res = await api.sendPost(REGISTER, buildRegisterPayload({ password: '123', passwordConfirm: '123' }));
      expect(res.status, `тело ответа: ${JSON.stringify(res.data)}`).toBe(400);
    });
  });

  test.describe('Граничные значения длины логина', () => {
    test('TC-REG-14: логин минимальной длины', async ({ api, users }) => {
      const payload = buildRegisterPayload({ login: loginOfLength(limits.login.min) });
      // Изоляция: коротких логинов мало, он мог остаться от прошлого прогона.
      // Удаляем заранее (не добавляя лишних символов к логину), затем создаём заново.
      await users.remove(payload.login);
      const res = await api.sendPost(REGISTER, payload);
      expect(res.status, `тело ответа: ${JSON.stringify(res.data)}`).toBe(201);
      users.track(payload.login);
    });

    test('TC-REG-15: логин максимальной длины', async ({ api, users }) => {
      const payload = buildRegisterPayload({ login: uniqueLogin().padEnd(limits.login.max, 'x') });
      const res = await api.sendPost(REGISTER, payload);
      expect(res.status, `тело ответа: ${JSON.stringify(res.data)}`).toBe(201);
      users.track(payload.login);
    });

    test('TC-REG-16: логин min-1', async ({ api }) => {
      const res = await api.sendPost(REGISTER, buildRegisterPayload({ login: loginOfLength(limits.login.min - 1) }));
      expect(res.status, `тело ответа: ${JSON.stringify(res.data)}`).toBe(400);
    });

    test('TC-REG-17: логин max+1', async ({ api }) => {
      const res = await api.sendPost(REGISTER, buildRegisterPayload({ login: loginOfLength(limits.login.max + 1) }));
      expect(res.status, `тело ответа: ${JSON.stringify(res.data)}`).toBe(400);
    });
    // TC-REG-18 (пустой логин) покрывается TC-REG-03
  });

  test.describe('Граничные значения длины пароля', () => {
    test('TC-REG-19: пароль минимальной длины', async ({ api, users }) => {
      const pwd = passwordOfLength(limits.password.min);
      const payload = buildRegisterPayload({ password: pwd, passwordConfirm: pwd });
      const res = await api.sendPost(REGISTER, payload);
      expect(res.status, `тело ответа: ${JSON.stringify(res.data)}`).toBe(201);
      users.track(payload.login);
    });

    test('TC-REG-20: пароль максимальной длины', async ({ api, users }) => {
      const pwd = passwordOfLength(limits.password.max);
      const payload = buildRegisterPayload({ password: pwd, passwordConfirm: pwd });
      const res = await api.sendPost(REGISTER, payload);
      expect(res.status, `тело ответа: ${JSON.stringify(res.data)}`).toBe(201);
      users.track(payload.login);
    });

    test('TC-REG-21: пароль min-1', async ({ api }) => {
      const pwd = passwordOfLength(limits.password.min - 1);
      const res = await api.sendPost(REGISTER, buildRegisterPayload({ password: pwd, passwordConfirm: pwd }));
      expect(res.status, `тело ответа: ${JSON.stringify(res.data)}`).toBe(400);
    });

    test('TC-REG-22: пароль max+1', async ({ api }) => {
      const pwd = passwordOfLength(limits.password.max + 1);
      const res = await api.sendPost(REGISTER, buildRegisterPayload({ password: pwd, passwordConfirm: pwd }));
      expect(res.status, `тело ответа: ${JSON.stringify(res.data)}`).toBe(400);
    });
    // TC-REG-23 (пустой пароль) покрывается TC-REG-04
  });

  test('TC-REG-25: повторная отправка той же формы не создаёт дубликат', async ({ api, users }) => {
    const payload = buildRegisterPayload();
    const first = await api.sendPost(REGISTER, payload);
    expect(first.status, `тело ответа: ${JSON.stringify(first.data)}`).toBe(201);
    users.track(payload.login);

    const second = await api.sendPost(REGISTER, payload);
    expect(second.status, `тело ответа: ${JSON.stringify(second.data)}`).toBe(409);
    // «В БД одна запись» проверяется отдельно запросом в БД
  });

  // TC-REG-24 (пароль скрыт при вводе) проверяется только в E2E
});
