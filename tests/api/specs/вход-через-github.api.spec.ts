import { config } from '../../shared/config';
import { OAUTH_SESSION_COOKIE_NAME, SESSION_COOKIE_NAME } from '../support/константы';
import { expectGuest, expectSecurityError, findCookie } from '../support/проверки-ошибок';
import { expect, test } from '../fixtures';

/** Сравнивает Location с ожидаемым адресом, допуская относительный и абсолютный вид. */
function expectLocation(actual: string | undefined, expected: string, origin: string): void {
  expect(actual, 'backend должен вернуть Location').toBeTruthy();

  const resolved = new URL(actual as string, origin);
  const target = new URL(expected, origin);

  expect(resolved.origin, `фактический Location: ${actual}`).toBe(target.origin);
  expect(resolved.pathname + resolved.search, `фактический Location: ${actual}`)
    .toBe(target.pathname + target.search);
}

/**
 * Вход через GitHub OAuth и временная HttpSession.
 * Полный обмен с GitHub здесь не проверяется (нужны реальные ключи и аккаунт) — только
 * корректный редирект и то, что временная сессия OAuth не даёт доступ к API.
 * Контракт: core/docs/api.md, core/docs/authentication.md.
 */
test.describe('Вход через GitHub (OAuth)', () => {
  test('Начало входа перенаправляет на GitHub и передаёт state (API-OAUTH-01)', async ({ api }) => {
    const res = await api.rootGet('/oauth2/authorization/github', { maxRedirects: 0 });

    expect(res.status, `тело ответа: ${JSON.stringify(res.data)}`).toBe(302);

    const location = res.headers['location'];
    expect(location, 'без Location браузер не уйдёт на GitHub').toBeTruthy();
    expect(location?.startsWith('https://github.com/login/oauth/authorize?'),
      `фактический Location: ${location}`).toBe(true);

    const authorize = new URL(location as string);
    expect(authorize.searchParams.get('client_id'), 'client_id обязателен для GitHub').toBeTruthy();
    expect(authorize.searchParams.get('state'), 'state защищает OAuth от подмены').toBeTruthy();
    expect(authorize.searchParams.get('redirect_uri') ?? '')
      .toContain('/login/oauth2/code/github');
    expect(authorize.searchParams.get('response_type'), 'authorization code flow').toBe('code');
    // Backend использует confidential OAuth client с client secret; PKCE проверяем, если включён.
    if (authorize.searchParams.has('code_challenge')) {
      expect(authorize.searchParams.get('code_challenge_method')).toBe('S256');
    }

    // Временная HttpSession создаётся для OAuth, но cookie приложения ещё нет
    expect(findCookie(res, OAUTH_SESSION_COOKIE_NAME), 'нужна временная OAuth-сессия').toBeDefined();
    expect(findCookie(res, SESSION_COOKIE_NAME), 'до завершения OAuth сессии приложения нет').toBeUndefined();
  });

  test('Временная сессия OAuth не даёт доступ к API (API-OAUTH-02)', async ({ api }) => {
    const start = await api.rootGet('/oauth2/authorization/github', { maxRedirects: 0 });
    expect(start.status).toBe(302);
    // Без этой проверки сценарий вырождается в «гость получает 401» (дубль API-ME-01)
    expect(findCookie(start, OAUTH_SESSION_COOKIE_NAME), 'предусловие: временная OAuth-сессия создана')
      .toBeDefined();

    const me = await api.get('/me');

    expectGuest(me);
  });

  test('Редирект после неудачного OAuth ведёт на LOGIN_FAILURE_URL без сессии (API-OAUTH-03)', async ({ api }) => {
    const res = await api.rootGet('/login/oauth2/code/github?code=fake&state=invalid', { maxRedirects: 0 });

    expect(res.status, `тело ответа: ${JSON.stringify(res.data)}`).toBe(302);
    expectLocation(res.headers['location'], config.loginFailureUrl, config.apiOrigin);
    expect(findCookie(res, SESSION_COOKIE_NAME), 'неудачный вход не создаёт сессию').toBeUndefined();
  });

  // ВАЖНО: на HTTP-уровне доказать именно привязку state к сессии нельзя без реального/замоканного
  // GitHub: и «state не совпал», и «state вообще не проверяется, но code фейковый» дают одинаковый
  // редирект на LOGIN_FAILURE_URL. Тест фиксирует сценарий отказа для чужого state (сессия не
  // создаётся), но не является доказательством защиты от login CSRF — она покрыта MockMvc-тестами core.
  test('Callback с чужим state не создаёт сессию (сценарий отказа) (API-OAUTH-04)', async ({ api }) => {
    // Два независимых cookie-jar — как два браузера
    const otherBrowser = await api.withSession('f'.repeat(64));

    const firstStart = await api.rootGet('/oauth2/authorization/github', { maxRedirects: 0 });
    const firstState = new URL(firstStart.headers['location'] as string).searchParams.get('state');
    expect(firstState, 'state первого браузера').toBeTruthy();

    const secondStart = await otherBrowser.rootGet('/oauth2/authorization/github', { maxRedirects: 0 });
    expect(secondStart.status).toBe(302);

    // Второй браузер предъявляет state первого — ожидаем отказ без выдачи сессии
    const callback = await otherBrowser.rootGet(
      `/login/oauth2/code/github?code=fake&state=${encodeURIComponent(firstState as string)}`,
      { maxRedirects: 0 },
    );

    expect(callback.status, `тело ответа: ${JSON.stringify(callback.data)}`).toBe(302);
    expectLocation(callback.headers['location'], config.loginFailureUrl, config.apiOrigin);
    expect(findCookie(callback, SESSION_COOKIE_NAME), 'чужой state не создаёт сессию').toBeUndefined();
  });

  // Известный дефект: GET /login?error отдаёт 404, хотя /login указан в core/docs/api.md
  // как публичная страница, и это дефолтный LOGIN_FAILURE_URL. Тест станет зелёным после фикса.
  test.fail('Страница после неудачного входа открывается, а не отдаёт 404 (API-OAUTH-05)', async ({ api }) => {
    test.info().annotations.push({
      type: 'defect',
      description: 'GET /login?error возвращает 404; страница входа не реализована',
    });
    const target = new URL(config.loginFailureUrl, config.apiOrigin);

    const res = await api.rootGet(`${target.pathname}${target.search}`);

    // 302 допустим, если LOGIN_FAILURE_URL ведёт на frontend; 500 и 404 — нет
    expect([200, 302], `GET ${target.pathname}${target.search} вернул ${res.status}`).toContain(res.status);
  });
});
