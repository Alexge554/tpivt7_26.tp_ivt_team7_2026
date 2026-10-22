import { config } from '../../shared/config';
import { CSRF_COOKIE_NAME, SESSION_COOKIE_NAME } from '../support/константы';
import {
  AUTH_REQUIRED, expectSecurityError, findCookie, FORBIDDEN,
} from '../support/проверки-ошибок';
import { expect, test } from '../fixtures';

/**
 * POST /api/v1/auth/logout — выход: отзыв текущей сессии, очистка cookie, 204 без тела.
 * CSRF проверяется до сессии, поэтому без токена выход запрещён и для гостя.
 * Контракт: core/docs/api.md, core/docs/authentication.md.
 */
test.describe('Выход из системы (POST /api/v1/auth/logout)', () => {
  test('Гость без CSRF-токена получает 403 forbidden (API-LOGOUT-01)', async ({ api }) => {
    const res = await api.post('/auth/logout');

    expectSecurityError(res, FORBIDDEN);
    expect(findCookie(res, SESSION_COOKIE_NAME), 'гостю нечего очищать').toBeUndefined();
  });

  test('Без CSRF-токена действующая сессия не отзывается (API-LOGOUT-02)', async ({ api, sessions }) => {
    const session = await sessions.createActiveSession();
    const client = await api.withSession(session.token);

    const res = await client.post('/auth/logout');

    expectSecurityError(res, FORBIDDEN);
    const me = await client.get('/auth/me');
    expect(me.status, 'после запрещённого выхода сессия должна остаться действующей').toBe(200);
  });

  test('С неверным CSRF-токеном сессия не отзывается (API-LOGOUT-03)', async ({ api, sessions }) => {
    const session = await sessions.createActiveSession();
    const client = await api.withSession(session.token);
    const csrf = await client.csrf();

    const res = await client.post('/auth/logout', {
      headers: { [csrf.headerName]: 'invalid-token' },
    });

    expectSecurityError(res, FORBIDDEN);
    expect((await client.get('/auth/me')).status).toBe(200);
  });

  test('С CSRF-токеном сессия отзывается, cookie очищаются, ответ 204 (API-LOGOUT-04)', async ({ api, sessions }) => {
    const session = await sessions.createActiveSession();
    const client = await api.withSession(session.token);
    expect((await client.get('/auth/me')).status, 'предусловие: сессия действует').toBe(200);

    const csrf = await client.csrf();
    const res = await client.post('/auth/logout', {
      headers: { [csrf.headerName]: csrf.token },
    });

    expect(res.status, `тело ответа: ${JSON.stringify(res.data)}`).toBe(204);
    expect(res.data, '204 приходит без тела').toBeUndefined();

    const cleared = findCookie(res, SESSION_COOKIE_NAME);
    expect(cleared, 'backend очищает cookie сессии').toBeDefined();
    expect(cleared?.value).toBe('');
    expect(cleared?.maxAge).toBe(0);
    expect(cleared?.path).toBe('/');
    expect(cleared?.domain, 'cookie должна быть host-only, без Domain').toBeUndefined();
    expect(cleared?.httpOnly).toBe(true);
    expect(cleared?.sameSite?.toLowerCase()).toBe('lax');
    expect(cleared?.secure, `Secure должен совпадать с SESSION_COOKIE_SECURE=${config.sessionCookieSecure}`)
      .toBe(config.sessionCookieSecure);

    // После выхода CSRF-токен тоже недействителен — cookie очищается
    const clearedCsrf = findCookie(res, CSRF_COOKIE_NAME);
    expect(clearedCsrf, 'выход очищает CSRF-cookie').toBeDefined();
    expect(clearedCsrf?.value).toBe('');

    // Отзыв проверяем с исходной cookie в чистом клиенте: cookie-jar первого клиента уже очищен
    const stale = await api.withSession(session.token);
    expectSecurityError(await stale.get('/auth/me'), AUTH_REQUIRED);
  });

  test('Повторный выход без сессии завершается успешно — 204 (API-LOGOUT-05)', async ({ api }) => {
    const csrf = await api.csrf();
    const first = await api.post('/auth/logout', { headers: { [csrf.headerName]: csrf.token } });
    expect(first.status, 'выход идемпотентен: сессии не было').toBe(204);

    // Выход очищает XSRF-cookie (core/docs/authentication.md: токен нужно получить повторно)
    const clearedCsrf = findCookie(first, CSRF_COOKIE_NAME);
    expect(clearedCsrf, 'выход очищает CSRF-cookie').toBeDefined();
    expect(clearedCsrf?.value).toBe('');

    // Старый токен без cookie больше не принимается — иначе очистка cookie бессмысленна
    const stale = await api.post('/auth/logout', { headers: { [csrf.headerName]: csrf.token } });
    expectSecurityError(stale, FORBIDDEN);

    const freshCsrf = await api.csrf();
    const second = await api.post('/auth/logout', { headers: { [freshCsrf.headerName]: freshCsrf.token } });

    expect(second.status, 'повторный выход с новым токеном успешен').toBe(204);
  });

  test('Выход отзывает только текущую сессию, остальные продолжают работать (API-LOGOUT-06)', async ({ api, sessions }) => {
    const user = await sessions.createUser();
    const currentToken = await sessions.createSession(user);
    const otherToken = await sessions.createSession(user);

    const client = await api.withSession(currentToken);
    const csrf = await client.csrf();
    const res = await client.post('/auth/logout', { headers: { [csrf.headerName]: csrf.token } });
    expect(res.status).toBe(204);

    const other = await api.withSession(otherToken);
    const me = await other.get('/auth/me');
    expect(me.status, 'другая сессия того же пользователя продолжает действовать').toBe(200);
  });

  test('Выход с истёкшей сессией завершается успешно — 204 (API-LOGOUT-07)', async ({ api, sessions }) => {
    const user = await sessions.createUser();
    const token = await sessions.createSession(user, { expiresInSeconds: -3600 });
    const client = await api.withSession(token);
    const csrf = await client.csrf();

    const res = await client.post('/auth/logout', { headers: { [csrf.headerName]: csrf.token } });

    expect(res.status, `тело ответа: ${JSON.stringify(res.data)}`).toBe(204);
    const cleared = findCookie(res, SESSION_COOKIE_NAME);
    expect(cleared, 'cookie сессии должна очищаться').toBeDefined();
    expect(cleared?.value).toBe('');
    expect(cleared?.maxAge).toBe(0);
  });

  test('Выход с отозванной сессией завершается успешно — 204 (API-LOGOUT-08)', async ({ api, sessions }) => {
    const user = await sessions.createUser();
    const token = await sessions.createSession(user, { revoked: true });
    const client = await api.withSession(token);
    const csrf = await client.csrf();

    const res = await client.post('/auth/logout', { headers: { [csrf.headerName]: csrf.token } });

    expect(res.status, `тело ответа: ${JSON.stringify(res.data)}`).toBe(204);
    const cleared = findCookie(res, SESSION_COOKIE_NAME);
    expect(cleared, 'cookie сессии должна очищаться').toBeDefined();
    expect(cleared?.value).toBe('');
    expect(cleared?.maxAge).toBe(0);
  });

  test('GET не выполняет выход — сессия остаётся действующей (API-LOGOUT-09)', async ({ api, sessions }) => {
    const session = await sessions.createActiveSession();
    const client = await api.withSession(session.token);

    // Выход должен быть только POST: GET не должен отзывать сессию (иначе это CSRF-вектор)
    const res = await client.get('/auth/logout');

    expect([404, 405], `фактический статус: ${res.status}`).toContain(res.status);
    expect((await client.get('/auth/me')).status, 'сессия не должна отзываться GET-запросом').toBe(200);
  });
});
