import type { ApiResponse } from '../clients/клиент-api';
import { CSRF_COOKIE_NAME, SESSION_COOKIE_NAME } from '../support/константы';
import { expectJsonObject, findCookie } from '../support/проверки-ошибок';
import { expect, test } from '../fixtures';

/** Health отражает готовность зависимостей: 200 только когда все компоненты up. */
function expectHealth(res: ApiResponse): void {
  const body = expectJsonObject(res);
  expect(body.components).toMatchObject({
    database: 'up',
    queue: expect.any(String),
    type_service: expect.any(String),
  });
  const components = body.components as Record<string, string>;
  expect(['up', 'down', 'not_configured', 'unsupported_configuration']).toContain(components.queue);
  expect(['up', 'down', 'not_configured']).toContain(components.type_service);
  const ready = Object.values(components).every((status) => status === 'up');
  expect(res.status).toBe(ready ? 200 : 503);
  expect(body.status).toBe(ready ? 'ok' : 'unavailable');
}

/** Публичный служебный маршрут; БД тестового окружения должна быть доступна. */
test.describe('Доступность сервиса (GET /health)', () => {
  test('Сервис без входа возвращает состояние зависимостей (API-HEALTH-01)', async ({ api }) => {
    const res = await api.rootGet('/health');
    expectHealth(res);

    expect(findCookie(res, SESSION_COOKIE_NAME), 'health не создаёт сессию').toBeUndefined();
    expect(findCookie(res, CSRF_COOKIE_NAME), 'health не выдаёт CSRF-cookie').toBeUndefined();
  });

  test('Посторонняя cookie сессии не мешает проверке доступности (API-HEALTH-02)', async ({ api }) => {
    const client = await api.withSession('a'.repeat(64));
    expectHealth(await client.rootGet('/health'));
  });
});
