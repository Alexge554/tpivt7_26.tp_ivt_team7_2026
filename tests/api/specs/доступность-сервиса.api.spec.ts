import { CSRF_COOKIE_NAME, SESSION_COOKIE_NAME } from '../support/константы';
import { findCookie } from '../support/проверки-ошибок';
import { expect, test } from '../fixtures';

/**
 * GET /health — единственный публичный служебный маршрут (core/docs/api.md).
 * Проверяется без сессии и без CSRF: это точка входа для smoke-проверок.
 */
test.describe('Доступность сервиса (GET /health)', () => {
  test('Сервис отвечает без входа и возвращает статус ok (API-HEALTH-01)', async ({ api }) => {
    const res = await api.rootGet('/health');

    expect(res.status, `тело ответа: ${JSON.stringify(res.data)}`).toBe(200);
    expect(res.contentType).toContain('application/json');
    expect(res.data).toEqual({ status: 'ok' });

    // Публичный GET не должен незаметно создавать сессию или выдавать CSRF-cookie
    expect(findCookie(res, SESSION_COOKIE_NAME), 'health не создаёт сессию').toBeUndefined();
    expect(findCookie(res, CSRF_COOKIE_NAME), 'health не выдаёт CSRF-cookie').toBeUndefined();
  });

  test('Посторонняя cookie сессии не мешает проверке доступности (API-HEALTH-02)', async ({ api }) => {
    const client = await api.withSession('a'.repeat(64));

    const res = await client.rootGet('/health');

    expect(res.status, `тело ответа: ${JSON.stringify(res.data)}`).toBe(200);
    expect(res.data).toEqual({ status: 'ok' });
  });
});
