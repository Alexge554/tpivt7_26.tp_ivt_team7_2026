import { config } from '../../shared/config';
import { expect, test } from '../fixtures';

const UNLISTED_ORIGIN = 'https://unlisted.example';

/** Соседний origin: тот же хост/протокол, другой порт — не должен быть разрешён. */
const ADJACENT_ORIGIN = (() => {
  const url = new URL(config.frontendOrigin);
  const port = Number(url.port || (url.protocol === 'https:' ? 443 : 80));
  url.port = String(port + 1);
  return url.origin;
})();

/** `null` приходит от sandboxed-iframe/file:// и не должен проходить CORS. */
const NULL_ORIGIN = 'null';

/** Все методы, которые разрешает core (CorsConfig). */
const ALLOWED_METHODS = ['GET', 'POST', 'PUT', 'PATCH', 'DELETE', 'OPTIONS'];

/** FRONTEND_ORIGIN backend должен совпадать с конфигурацией тестов, иначе CORS-проверки бессмысленны. */
const hint = `Проверьте, что FRONTEND_ORIGIN backend = ${config.frontendOrigin}`;

/**
 * CORS: разрешён только один origin (FRONTEND_ORIGIN), с cookie и заголовком CSRF.
 * Контракт: core/docs/authentication.md («Настройки авторизации»).
 */
test.describe('Межсайтовые запросы (CORS)', () => {
  test('Запрос с адреса frontend проходит preflight и получает CORS-заголовки (API-CORS-01)', async ({ api }) => {
    const res = await api.preflight('/auth/logout', {
      headers: {
        Origin: config.frontendOrigin,
        'Access-Control-Request-Method': 'POST',
        'Access-Control-Request-Headers': 'content-type,x-xsrf-token',
      },
    });

    expect([200, 204], `тело ответа: ${JSON.stringify(res.data)}. ${hint}`).toContain(res.status);
    expect(res.headers['access-control-allow-origin'], hint).toBe(config.frontendOrigin);
    expect(res.headers['access-control-allow-credentials']).toBe('true');
    expect(res.headers['vary']?.toLowerCase(), 'Vary: Origin обязателен для кэшей').toContain('origin');

    const allowedMethods = (res.headers['access-control-allow-methods'] ?? '')
      .split(',').map((method) => method.trim().toUpperCase()).filter(Boolean);
    expect(allowedMethods.sort(), 'набор разрешённых методов фиксирован CorsConfig')
      .toEqual([...ALLOWED_METHODS].sort());
    expect(allowedMethods, 'нельзя разрешать все методы через *').not.toContain('*');

    const allowedHeaders = (res.headers['access-control-allow-headers'] ?? '').toLowerCase();
    expect(allowedHeaders, 'заголовок CSRF должен быть разрешён').toContain('x-xsrf-token');
    expect(allowedHeaders, 'Content-Type должен быть разрешён').toContain('content-type');
  });

  test('Запрос с чужого адреса отклоняется без CORS-заголовков (API-CORS-02)', async ({ api }) => {
    const res = await api.preflight('/me', {
      headers: {
        Origin: UNLISTED_ORIGIN,
        'Access-Control-Request-Method': 'GET',
      },
    });

    expect(res.status, 'запрос с неразрешённого origin должен быть отклонён').toBe(403);
    expect(res.headers['access-control-allow-origin']).toBeUndefined();
    expect(res.headers['access-control-allow-credentials']).toBeUndefined();
  });

  test('Ответ с адреса frontend содержит CORS-заголовки (API-CORS-03)', async ({ api }) => {
    const res = await api.rootGet('/health', { headers: { Origin: config.frontendOrigin } });

    expect([200, 503], hint).toContain(res.status);
    expect(res.headers['access-control-allow-origin']).toBe(config.frontendOrigin);
    expect(res.headers['access-control-allow-credentials']).toBe('true');
    expect(res.headers['vary']?.toLowerCase()).toContain('origin');
  });

  test('CORS-заголовки сохраняются на ответе 401 (API-CORS-04)', async ({ api }) => {
    const res = await api.get('/projects', { headers: { Origin: config.frontendOrigin } });

    expect(res.status, 'без сессии проекты недоступны').toBe(401);
    expect(res.headers['access-control-allow-origin'], 'frontend должен уметь прочитать 401').toBe(config.frontendOrigin);
  });

  test('Обычный запрос с чужого адреса отклоняется (API-CORS-05)', async ({ api }) => {
    const res = await api.rootGet('/health', { headers: { Origin: UNLISTED_ORIGIN } });

    expect(res.status, 'CORS-фильтр отказывает до обработки запроса').toBe(403);
    expect(res.headers['access-control-allow-origin']).toBeUndefined();
  });

  test('Preflight с запрещённым заголовком отклоняется (API-CORS-06)', async ({ api }) => {
    const res = await api.preflight('/auth/logout', {
      headers: {
        Origin: config.frontendOrigin,
        'Access-Control-Request-Method': 'POST',
        'Access-Control-Request-Headers': 'x-custom-header',
      },
    });

    expect(res.status, 'неизвестный заголовок не должен разрешаться').toBe(403);
    expect(res.headers['access-control-allow-origin']).toBeUndefined();
  });

  test('Соседний origin (другой порт) не разрешён (API-CORS-07)', async ({ api }) => {
    const res = await api.preflight('/me', {
      headers: {
        Origin: ADJACENT_ORIGIN,
        'Access-Control-Request-Method': 'GET',
      },
    });

    expect(res.status, `разрешён только ${config.frontendOrigin}`).toBe(403);
    expect(res.headers['access-control-allow-origin']).toBeUndefined();
  });

  test('Origin: null не разрешён (API-CORS-08)', async ({ api }) => {
    const res = await api.preflight('/me', {
      headers: {
        Origin: NULL_ORIGIN,
        'Access-Control-Request-Method': 'GET',
      },
    });

    expect(res.status, 'sandboxed-iframe/file:// не должны получать доступ').toBe(403);
    expect(res.headers['access-control-allow-origin']).toBeUndefined();
  });
});
