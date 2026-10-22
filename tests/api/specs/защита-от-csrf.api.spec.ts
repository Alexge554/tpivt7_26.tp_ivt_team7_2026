import { config } from '../../shared/config';
import { CSRF_COOKIE_NAME, CSRF_HEADER_NAME, SESSION_COOKIE_NAME } from '../support/константы';
import {
  expectJsonObject, expectNoStore, expectSecurityError, findCookie, FORBIDDEN,
} from '../support/проверки-ошибок';
import { expect, test } from '../fixtures';

/**
 * GET /api/v1/auth/csrf — отдельный защитный токен для изменяющих запросов.
 * Контракт: core/docs/api.md, core/docs/authentication.md («CSRF и изменяющие запросы»).
 */
test.describe('Защита от CSRF (GET /api/v1/auth/csrf)', () => {
  test('Публичный запрос получает токен и имя заголовка X-XSRF-TOKEN (API-CSRF-01)', async ({ api }) => {
    const res = await api.get('/auth/csrf');

    expect(res.status, `тело ответа: ${JSON.stringify(res.data)}`).toBe(200);
    expectNoStore(res);

    const body = expectJsonObject(res);
    expect(typeof body.token, 'token — строка').toBe('string');
    expect((body.token as string).length, 'token не должен быть пустым').toBeGreaterThan(0);
    expect(body.header_name).toBe(CSRF_HEADER_NAME);
    expect(findCookie(res, SESSION_COOKIE_NAME), 'csrf не создаёт сессию').toBeUndefined();
  });

  test('Cookie XSRF-TOKEN защищена от JavaScript, Path=/ и SameSite=Lax (API-CSRF-02)', async ({ api }) => {
    const res = await api.get('/auth/csrf');

    const cookie = findCookie(res, CSRF_COOKIE_NAME);
    expect(cookie, `Set-Cookie ${CSRF_COOKIE_NAME} должен быть в ответе`).toBeDefined();
    expect(cookie?.value, 'значение cookie не пустое').toBeTruthy();
    expect(cookie?.httpOnly, 'значение нельзя прочитать из JavaScript').toBe(true);
    expect(cookie?.path).toBe('/');
    expect(cookie?.sameSite?.toLowerCase()).toBe('lax');
    expect(cookie?.secure, `Secure должен совпадать с SESSION_COOKIE_SECURE=${config.sessionCookieSecure}`)
      .toBe(config.sessionCookieSecure);
  });

  test('Токен выдаётся и при посторонней cookie сессии (API-CSRF-03)', async ({ api }) => {
    const client = await api.withSession('b'.repeat(64));

    const res = await client.get('/auth/csrf');

    expect(res.status, `тело ответа: ${JSON.stringify(res.data)}`).toBe(200);
    expect((res.data as { header_name?: string }).header_name).toBe(CSRF_HEADER_NAME);
  });

  test('Значение cookie не принимается вместо токена из ответа (API-CSRF-04)', async ({ api }) => {
    const res = await api.get('/auth/csrf');
    expect(res.status, `тело ответа: ${JSON.stringify(res.data)}`).toBe(200);

    const body = expectJsonObject(res);
    expect(typeof body.token, 'token из ответа — строка').toBe('string');
    expect(body.header_name, 'имя заголовка обязано быть в ответе').toBe(CSRF_HEADER_NAME);

    const cookie = findCookie(res, CSRF_COOKIE_NAME);
    expect(cookie, 'для проверки нужна XSRF-cookie').toBeDefined();

    // Документация требует передавать token из ответа, а не значение cookie.
    // Примечание: конкретное поведение (403 вместо 204) зависит от XOR-маскировки Spring
    // (XorCsrfTokenRequestAttributeHandler). Это контракт проекта, а не самостоятельный
    // security-инвариант; защиту от подделки проверяет API-CSRF-05.
    const wrong = await api.post('/auth/logout', {
      headers: { [body.header_name as string]: cookie?.value ?? '' },
    });
    expectSecurityError(wrong, FORBIDDEN);

    // Положительный контроль: token из JSON с той же cookie — принимается
    const csrf = await api.csrf();
    const accepted = await api.post('/auth/logout', { headers: { [csrf.headerName]: csrf.token } });
    expect(accepted.status, `тело ответа: ${JSON.stringify(accepted.data)}`).toBe(204);
  });

  test('Токен уникален для клиента и привязан к его XSRF-cookie (API-CSRF-05)', async ({ api }) => {
    const first = await api.csrf();

    // Второй клиент — отдельный cookie-jar (как другой браузер)
    const otherClient = await api.withSession('f'.repeat(64));
    const second = await otherClient.csrf();

    expect(first.token, 'токены разных клиентов не должны совпадать').not.toBe(second.token);

    // Чужой токен с cookie второго клиента не проходит — значение сверяется с cookie, а не глобально
    const foreign = await otherClient.post('/auth/logout', {
      headers: { [first.headerName]: first.token },
    });
    expectSecurityError(foreign, FORBIDDEN);

    // Свой токен того же клиента — проходит
    const own = await otherClient.post('/auth/logout', {
      headers: { [second.headerName]: second.token },
    });
    expect(own.status, `тело ответа: ${JSON.stringify(own.data)}`).toBe(204);
  });

  // Известный дефект: Spring принимает токен параметром URL (_csrf), хотя документация
  // требует заголовок, а токен в URL утекает через логи/Referer. Тест станет зелёным после фикса.
  test.fail('CSRF-токен не должен приниматься параметром в URL (API-CSRF-06)', async ({ api }) => {
    test.info().annotations.push({
      type: 'defect',
      description: 'CSRF-токен принимается как _csrf в query; документация требует заголовок',
    });
    const csrf = await api.csrf();

    const res = await api.post(`/auth/logout?_csrf=${encodeURIComponent(csrf.token)}`);

    expect(res.status, 'токен из URL не должен приниматься').toBe(403);
  });
});
