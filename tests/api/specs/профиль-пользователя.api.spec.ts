import { CSRF_HEADER_NAME, SESSION_COOKIE_NAME } from '../support/константы';
import {
  expectAuthenticated, expectGuest, expectJsonObject, expectNoStore, findCookie,
} from '../support/проверки-ошибок';
import { sessionTokenHash } from '../support/сессии';
import { expect, test } from '../fixtures';

/** Поля, которых в профиле быть не должно: исходный токен сессии, его хэш и camelCase-дубль. */
const FORBIDDEN_FIELDS = ['token', 'token_hash', 'tokenHash', 'avatarUrl', 'sessionId'];

/**
 * GET /api/v1/me — профиль текущего пользователя.
 * Текущего пользователя определяет сессия (cookie), а не идентификатор в запросе.
 * Контракт: core/docs/api.md, core/docs/authentication.md.
 */
test.describe('Профиль текущего пользователя (GET /api/v1/me)', () => {
  test('Без сессии возвращается гостевой профиль — 200 и user: null (API-ME-01)', async ({ api }) => {
    const res = await api.get('/me');

    expectGuest(res);
    expect(findCookie(res, SESSION_COOKIE_NAME), 'гостевой запрос не должен создавать сессию').toBeUndefined();
  });

  test('С несуществующим токеном сессии профиль недоступен — гостевой ответ (API-ME-02)', async ({ api }) => {
    const client = await api.withSession('f'.repeat(64));

    expectGuest(await client.get('/me'));
  });

  test('С токеном неверного формата профиль недоступен — гостевой ответ (API-ME-03)', async ({ api }) => {
    const client = await api.withSession('not-a-session-token');

    expectGuest(await client.get('/me'));
  });

  test('С действующей сессией возвращается профиль без секретов и с avatar_url (API-ME-04)', async ({ api, sessions }) => {
    const { user, token } = await sessions.createActiveSession();
    const client = await api.withSession(token);

    const res = await client.get('/me');

    expect(res.status, `тело ответа: ${JSON.stringify(res.data)}`).toBe(200);
    expectNoStore(res);

    const body = expectJsonObject(res).user as Record<string, unknown>;
    expect(body).toMatchObject({
      id: user.id,
      login: user.login,
      name: user.name,
      avatar_url: user.avatarUrl,
    });

    // Проверяем не «ровно эти поля», а что секретов и camelCase-дубля в ответе нет
    for (const field of FORBIDDEN_FIELDS) {
      expect(body, `в профиле не должно быть поля ${field}`).not.toHaveProperty(field);
    }
  });

  test('Поля name и avatar_url могут быть null (API-ME-05)', async ({ api, sessions }) => {
    const { user, token } = await sessions.createActiveSession({ name: null, avatarUrl: null });
    const client = await api.withSession(token);

    const res = await client.get('/me');

    expect(res.status).toBe(200);
    expect(res.data).toMatchObject({ user: {
      id: user.id,
      login: user.login,
      name: null,
      avatar_url: null,
    } });
  });

  test('С истёкшей сессией профиль недоступен — гостевой ответ (API-ME-06)', async ({ api, sessions }) => {
    const user = await sessions.createUser();
    const token = await sessions.createSession(user, { expiresInSeconds: -3600 });
    const client = await api.withSession(token);

    expectGuest(await client.get('/me'));
  });

  test('С отозванной сессией профиль недоступен — гостевой ответ (API-ME-07)', async ({ api, sessions }) => {
    const user = await sessions.createUser();
    const token = await sessions.createSession(user, { revoked: true });
    const client = await api.withSession(token);

    expectGuest(await client.get('/me'));
  });

  test('Параметры запроса не подменяют текущего пользователя (API-ME-08)', async ({ api, sessions }) => {
    const current = await sessions.createActiveSession();
    const other = await sessions.createActiveSession();
    const client = await api.withSession(current.token);

    const query = new URLSearchParams({
      id: other.user.id,
      userId: other.user.id,
      login: other.user.login,
    });
    const res = await client.get(`/me?${query.toString()}`);

    expect(res.status, `тело ответа: ${JSON.stringify(res.data)}`).toBe(200);
    expect(res.data).toMatchObject({ user: {
      id: current.user.id,
      login: current.user.login,
      name: current.user.name,
      avatar_url: current.user.avatarUrl,
    } });
  });

  test('Хэш токена из БД не подходит вместо токена сессии (API-ME-09)', async ({ api, sessions }) => {
    const { user, token } = await sessions.createActiveSession();

    // Утечка БД не должна давать вход: backend хранит SHA-256, а не токен
    const withHash = await api.withSession(sessionTokenHash(token));
    expectGuest(await withHash.get('/me'));

    const withToken = await api.withSession(token);
    const res = await withToken.get('/me');
    expectAuthenticated(res, user);
  });

  test('CSRF-токен не требуется для чтения профиля (API-ME-10)', async ({ api, sessions }) => {
    const { user, token } = await sessions.createActiveSession();
    const client = await api.withSession(token);

    const res = await client.get('/me', { headers: { [CSRF_HEADER_NAME]: 'garbage' } });

    expect(res.status, `тело ответа: ${JSON.stringify(res.data)}`).toBe(200);
    expect(res.data).toMatchObject({ user: { id: user.id, login: user.login } });
  });

  test('Параллельные запросы не смешивают пользователей (API-ME-12)', async ({ api, sessions }) => {
    const first = await sessions.createActiveSession();
    const second = await sessions.createActiveSession();
    const firstClient = await api.withSession(first.token);
    const secondClient = await api.withSession(second.token);

    const results = await Promise.all(
      Array.from({ length: 20 }, (_, index) => {
        const client = index % 2 === 0 ? firstClient : secondClient;
        const expected = index % 2 === 0 ? first.user : second.user;
        return client.get('/me').then((res) => ({ res, expected }));
      }),
    );

    // Утечка SecurityContext между потоками выдала бы чужой профиль
    for (const { res, expected } of results) {
      expect(res.status, `тело ответа: ${JSON.stringify(res.data)}`).toBe(200);
      expect(res.data).toMatchObject({ user: { id: expected.id, login: expected.login } });
    }
  });

  const INVALID_SESSION_TOKENS = [
    { case: 'пустое значение', token: '' },
    { case: 'не hex', token: 'not-a-session-token' },
    { case: 'верхний регистр', token: 'A'.repeat(64) },
    { case: 'слишком длинный', token: 'a'.repeat(1000) },
    // Не-ASCII в заголовке Cookie запрещён транспортом, браузер кодирует его процентами
    { case: 'URL-кодированный мусор', token: '%D1%82%D0%BE%D0%BA%D0%B5%D0%BD' },
  ] as const;

  for (const { case: caseName, token } of INVALID_SESSION_TOKENS) {
    test(`Некорректный токен сессии (${caseName}) — гостевой ответ, а не 5xx (API-ME-13)`, async ({ api }) => {
      const client = await api.withSession(token);

      const res = await client.get('/me');

      expectGuest(res);
      expect(res.status, 'некорректная cookie не должна ломать сервер').toBeLessThan(500);
    });
  }

  test('Запросы к профилю не продлевают срок сессии (API-ME-11)', async ({ api, sessions }) => {
    const { user, token } = await sessions.createActiveSession();
    const expiresBefore = await sessions.sessionExpiresAt(token);

    const client = await api.withSession(token);
    expectAuthenticated(await client.get('/me'), user);

    const expiresAfter = await sessions.sessionExpiresAt(token);
    expect(expiresAfter.toISOString(), 'сессия не продлевается при каждом запросе')
      .toBe(expiresBefore.toISOString());
  });
});
