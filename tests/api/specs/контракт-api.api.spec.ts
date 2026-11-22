import { SESSION_COOKIE_NAME } from '../support/константы';
import {
  AUTH_REQUIRED, expectJsonObject, expectSecurityError, findCookie,
} from '../support/проверки-ошибок';
import { expect, test } from '../fixtures';

/** Маршруты, которые действительно есть в backend (core/docs/api.md). */
const IMPLEMENTED = ['/health', '/api/v1/me', '/api/v1/auth/csrf'];

/**
 * Маршруты удалённых сценариев: регистрация и вход по логину/паролю не реализованы,
 * вход только через GitHub OAuth. Тесты на них были лишними и удалены.
 */
const REMOVED = ['/api/v1/auth/register', '/api/v1/auth/login', '/api/v1/users'];

type OpenApiOperation = {
  parameters?: Array<{ name?: string; in?: string; required?: boolean }>;
  responses?: Record<string, {
    content?: Record<string, { schema?: { $ref?: string } }>;
  }>;
};

interface OpenApiDocument {
  openapi?: string;
  paths?: Record<string, { get?: OpenApiOperation }>;
  components?: { schemas?: Record<string, { properties?: Record<string, { $ref?: string }> }> };
}

/**
 * GET /v3/api-docs — контракт, который backend публикует сам.
 * Тест фиксирует, что тесты и документация описывают один и тот же набор маршрутов.
 */
test.describe('Контракт API (GET /v3/api-docs)', () => {
  test('Описание API содержит только реализованные маршруты (API-CONTRACT-01)', async ({ api }) => {
    const res = await api.rootGet('/v3/api-docs');

    expect(res.status, `тело ответа: ${JSON.stringify(res.data)}`).toBe(200);
    const doc = expectJsonObject(res) as OpenApiDocument;

    expect(doc.openapi, 'схема должна быть OpenAPI 3.x').toMatch(/^3\./);

    const paths = Object.keys(doc.paths ?? {});
    expect(paths.length, 'OpenAPI не должен быть пустым').toBeGreaterThan(0);

    for (const path of IMPLEMENTED) {
      expect(paths, `маршрут ${path} реализован и должен быть в OpenAPI`).toContain(path);
    }

    for (const path of REMOVED) {
      expect(paths, `маршрута ${path} нет в backend — не должно быть и в контракте`).not.toContain(path);
    }
  });

  test('В схеме профиля поле называется avatar_url (API-CONTRACT-02)', async ({ api }) => {
    const res = await api.rootGet('/v3/api-docs');
    expect(res.status).toBe(200);
    const doc = expectJsonObject(res) as OpenApiDocument;

    // Ищем схему через $ref ответа /me, а не по имени Java-класса: переименование DTO не сломает тест.
    // Медиа-ключ не фиксируем (*/* у springdoc, application/json у других версий) — ищем любой $ref.
    const okResponse = doc.paths?.['/api/v1/me']?.get?.responses?.['200'];
    const ref = Object.values(okResponse?.content ?? {})
      .map((entry) => entry.schema?.$ref)
      .find((value): value is string => typeof value === 'string' && value.length > 0);
    expect(ref, 'ответ /me должен ссылаться на схему профиля').toBeTruthy();

    const schemaName = (ref as string).split('/').pop() as string;
    const wrapper = doc.components?.schemas?.[schemaName];
    const userRef = wrapper?.properties?.user?.$ref;
    expect(userRef, 'обёртка /me должна содержать схему user').toBeTruthy();
    const profile = doc.components?.schemas?.[(userRef as string).split('/').pop() as string];
    expect(profile, 'схема профиля должна быть в OpenAPI').toBeDefined();

    const properties = Object.keys(profile?.properties ?? {});
    for (const field of ['id', 'login', 'name', 'avatar_url']) {
      expect(properties, `в схеме профиля должно быть поле ${field}`).toContain(field);
    }
    expect(properties, 'camelCase-дубль avatarUrl не должен попадать в контракт').not.toContain('avatarUrl');
  });

  test('Парольной регистрации и входа нет и на HTTP-уровне (API-CONTRACT-03)', async ({ api }) => {
    // Проверяем не только OpenAPI: скрытая (@Hidden) ручка не должна существовать в HTTP
    const csrf = await api.csrf();

    const register = await api.post('/auth/register', { headers: { [csrf.headerName]: csrf.token } });
    expectSecurityError(register, AUTH_REQUIRED);
    expect(findCookie(register, SESSION_COOKIE_NAME), 'регистрация не создаёт сессию').toBeUndefined();

    const login = await api.get('/auth/login');
    expectSecurityError(login, AUTH_REQUIRED);
  });

  test('Закрытый маршрут без сессии отвечает 401, а не 404 (API-CONTRACT-04)', async ({ api }) => {
    // anyRequest().authenticated(): закрытость не должна зависеть от наличия контроллера
    const res = await api.get('/projects');

    expectSecurityError(res, AUTH_REQUIRED);
  });

  test('Каталог правил требует авторизации (API-CONTRACT-06)', async ({ api }) => {
    const res = await api.get('/rules');

    expectSecurityError(res, AUTH_REQUIRED);
  });

  test('Создание проекта без сессии возвращает 401 при действующем CSRF (API-CONTRACT-07, tpivt7_26-93)', async ({ api }) => {
    const csrf = await api.csrf();

    const res = await api.post('/projects', {
      headers: { [csrf.headerName]: csrf.token },
      data: { name: 'auth-check', repo_full_name: 'acme/auth-check' },
    });

    expectSecurityError(res, AUTH_REQUIRED);
  });

  // Известный дефект: springdoc объявляет csrfToken аргументом контроллера как required query-параметр,
  // из-за чего сгенерированные клиенты будут требовать его в каждом запросе. Станет зелёным после фикса.
  test.fail('В OpenAPI у /auth/csrf нет обязательного query-параметра (API-CONTRACT-05)', async ({ api }) => {
    test.info().annotations.push({
      type: 'defect',
      description: 'springdoc: csrfToken объявлен required query-параметром /api/v1/auth/csrf',
    });
    const res = await api.rootGet('/v3/api-docs');
    expect(res.status).toBe(200);
    const doc = expectJsonObject(res) as OpenApiDocument;

    const parameters = doc.paths?.['/api/v1/auth/csrf']?.get?.parameters ?? [];
    const requiredQuery = parameters.filter((parameter) => parameter.in === 'query' && parameter.required);

    expect(requiredQuery, 'csrfToken — аргумент контроллера, а не параметр запроса').toEqual([]);
  });
});
