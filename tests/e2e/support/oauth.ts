import { expect, Page } from '@playwright/test';
import { config } from '../../shared/config';

const OAUTH_START = `${config.apiOrigin}/oauth2/authorization/github`;

/**
 * Проверяет, что действие начинает GitHub OAuth на backend и backend отдаёт
 * корректный редирект на GitHub.
 *
 * Запрос к backend перехватываем и читаем его настоящий ответ с `maxRedirects: 0`:
 * проверяем сформированный backend-ом Location (client_id, state, PKCE, callback),
 * но не ходим на github.com — тест не зависит от внешней сети.
 */
export async function expectGithubRedirect(page: Page, trigger: () => Promise<void>): Promise<void> {
  const locations: URL[] = [];

  await page.route('**/oauth2/authorization/github', async (route) => {
    expect(route.request().url(), 'frontend должен идти в OAuth backend').toBe(OAUTH_START);

    const response = await route.fetch({ maxRedirects: 0 });
    const location = response.headers()['location'];
    if (!location) {
      throw new Error(`[e2e] backend не вернул Location на ${OAUTH_START}: статус ${response.status()}`);
    }
    locations.push(new URL(location));

    // Заглушка вместо GitHub: навигация остаётся на backend-адресе
    await route.fulfill({
      status: 200,
      contentType: 'text/html; charset=utf-8',
      body: '<!doctype html><title>GitHub OAuth stub</title>',
    });
  });

  await trigger();
  await expect(page).toHaveURL(OAUTH_START);

  const authorization = locations.at(0);
  if (!authorization) {
    throw new Error('[e2e] клик не привёл к запросу на /oauth2/authorization/github');
  }

  expect(authorization.origin, 'backend должен перенаправлять на GitHub').toBe('https://github.com');
  expect(authorization.pathname).toBe('/login/oauth/authorize');

  const clientId = authorization.searchParams.get('client_id') ?? '';
  expect(clientId, 'в редиректе должен быть client_id OAuth App').toBeTruthy();
  expect(clientId, 'backend не должен отдавать неразрешённый плейсхолдер вместо client_id')
    .not.toMatch(/\$\{/);
  expect(authorization.searchParams.get('state'), 'backend должен добавить state против OAuth CSRF')
    .toBeTruthy();
  expect(authorization.searchParams.get('code_challenge'), 'должен использоваться PKCE').toBeTruthy();
  expect(authorization.searchParams.get('code_challenge_method')).toBe('S256');
  expect(authorization.searchParams.get('redirect_uri'), 'callback OAuth App указывает на backend')
    .toBe(`${config.apiOrigin}/login/oauth2/code/github`);
}
