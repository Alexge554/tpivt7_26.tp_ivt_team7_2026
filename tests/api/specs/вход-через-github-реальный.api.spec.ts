import { config } from '../../shared/config';
import { SESSION_COOKIE_NAME } from '../support/константы';
import {
  AUTH_REQUIRED, expectJsonObject, expectSecurityError,
} from '../support/проверки-ошибок';
import {
  githubAuthHint, githubAuthMode, hasGithubAuth, openGithubSession,
} from '../support/github-oauth';
import { sessionTokenHash } from '../support/сессии';
import { expect, test } from '../fixtures';

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

/**
 * Настоящий вход через GitHub: единственный способ проверить путь выдачи сессии
 * (cookie, redirect, хэш в БД), который иначе остаётся не покрытым.
 *
 * Требует тестовый GitHub-аккаунт: `npm run oauth:login` или GITHUB_TEST_LOGIN/PASSWORD.
 * Без него весь файл пропускается — см. tests/README.md.
 */
test.describe('Реальный вход через GitHub OAuth', () => {
  // Один настоящий вход на файл: последовательный режим, а не 4 параллельных логина
  test.describe.configure({ mode: 'serial' });

  // Настоящий вход в GitHub занимает 20+ с, а фикстура githubSession логинится ещё до
  // начала теста и не укладывалась в дефолтные 30 с под нагрузкой параллельных воркеров.
  test.slow();

  test.skip(!hasGithubAuth(), githubAuthHint());

  test('API-OAUTH-REAL-01: вход выдаёт HttpOnly-сессию и уводит на LOGIN_SUCCESS_URL', async ({ githubSession }) => {
    expect(githubAuthMode(), 'режим входа').not.toBe('none');

    const cookies = await githubSession.context.cookies(config.apiOrigin);
    const cookie = cookies.find((item) => item.name === SESSION_COOKIE_NAME);
    expect(cookie, 'после входа должна быть cookie сессии').toBeDefined();
    expect(cookie?.value, 'токен — 32 случайных байта в hex').toMatch(/^[0-9a-f]{64}$/);
    expect(cookie?.value).toBe(githubSession.token);
    expect(cookie?.httpOnly, 'cookie недоступна из JavaScript').toBe(true);
    expect(cookie?.path).toBe('/');
    expect(cookie?.sameSite?.toLowerCase()).toBe('lax');
    expect(cookie?.secure).toBe(config.sessionCookieSecure);
    expect(cookie?.domain, 'cookie host-only, без Domain').toBe(new URL(config.apiOrigin).hostname);

    const target = new URL(config.loginSuccessUrl, config.apiOrigin);
    expect(
      githubSession.finalUrl.startsWith(`${target.origin}${target.pathname}`),
      `фактический URL после входа: ${githubSession.finalUrl}; ожидался ${target.href}`,
    ).toBe(true);
  });

  test('API-OAUTH-REAL-02: профиль соответствует тестовому GitHub-аккаунту', async ({ api, githubSession }) => {
    const client = await api.withSession(githubSession.token);
    const res = await client.get('/auth/me');

    expect(res.status, `тело ответа: ${JSON.stringify(res.data)}`).toBe(200);
    const body = expectJsonObject(res);
    expect(body.id, 'id — UUID пользователя AutoReview').toMatch(UUID);
    expect(typeof body.login, 'логин должен быть строкой').toBe('string');
    expect((body.login as string).length).toBeGreaterThan(0);

    // GITHUB_TEST_LOGIN может быть email — сравниваем только когда это похоже на логин
    const expectedLogin = config.github.login && !config.github.login.includes('@')
      ? config.github.login.toLowerCase()
      : undefined;
    if (expectedLogin) {
      expect(String(body.login).toLowerCase(), 'backend хранит GitHub-логин тестового аккаунта')
        .toBe(expectedLogin);
    }
    if (githubSession.login) {
      expect(String(body.login).toLowerCase()).toBe(githubSession.login.toLowerCase());
    }
  });

  test('API-OAUTH-REAL-03: в БД хранится SHA-256 токена, а не сам токен', async ({ githubSession, sessions }) => {
    const hash = sessionTokenHash(githubSession.token);

    expect(await sessions.hasSessionWithHashValue(hash), 'сессия должна храниться по SHA-256').toBe(true);
    expect(await sessions.hasSessionWithHashValue(githubSession.token), 'сырой токен в БД не хранится')
      .toBe(false);
  });

  test('API-OAUTH-REAL-04: выход с CSRF отзывает реальную сессию', async ({ browser, api }) => {
    // Отдельный вход: не отзываем сессию worker-фикстуры, которой пользуются другие тесты
    const session = await openGithubSession(browser);

    try {
      const client = await api.withSession(session.token);
      expect((await client.get('/auth/me')).status, 'предусловие: сессия действует').toBe(200);

      const csrf = await client.csrf();
      const res = await client.post('/auth/logout', { headers: { [csrf.headerName]: csrf.token } });
      expect(res.status, `тело ответа: ${JSON.stringify(res.data)}`).toBe(204);

      const stale = await api.withSession(session.token);
      expectSecurityError(await stale.get('/auth/me'), AUTH_REQUIRED);
    } finally {
      await session.close();
    }
  });
});
