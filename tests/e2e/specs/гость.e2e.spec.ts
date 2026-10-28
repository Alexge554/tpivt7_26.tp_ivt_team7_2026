import { config } from '../../shared/config';
import { expect, test } from '../fixtures';
import { expectGithubRedirect } from '../support/oauth';

/**
 * Гость: backend отвечает 401, интерфейс показывает экран входа,
 * а любые попытки начать работу уводят в GitHub OAuth.
 */
test.describe('E2E: гость', () => {
  test('E2E-GUEST-01: без сессии показан экран входа, /auth/me отвечает 401', async ({
    app, header, page,
  }) => {
    const { me } = await app.open('guest');

    expect(me.status(), 'без cookie сессии backend должен вернуть 401').toBe(401);
    expect(me.headers()['access-control-allow-origin']).toBe(new URL(config.baseUrl).origin);

    // Тело cross-origin fetch-ответа Playwright дочитать не может (запрос уже прочитан
    // страницей), поэтому контракт ошибки проверяем из самой страницы — это заодно
    // доказывает, что CORS с credentials действительно работает.
    const contract = await page.evaluate(async (apiUrl) => {
      const response = await fetch(`${apiUrl}/auth/me`, {
        credentials: 'include',
        headers: { Accept: 'application/json' },
      });
      const body = await response.json() as { error?: { code?: string } };
      return { status: response.status, code: body.error?.code };
    }, config.apiUrl);

    expect(contract.status).toBe(401);
    expect(contract.code).toBe('auth_required');

    await expect(app.guestView).toBeVisible();
    await expect(app.newCheckView).toBeHidden();
    await expect(header.guestLoginButton).toBeVisible();
    await expect(header.userWrapper).toBeHidden();
    await expect(header.projectsWrapper).toBeHidden();
  });

  test('E2E-GUEST-02: кнопка «Войти» в шапке начинает GitHub OAuth', async ({ app, header, page }) => {
    await app.open('guest');

    await expectGithubRedirect(page, () => header.guestLoginButton.click());
  });

  test('E2E-GUEST-03: кнопка «Войти через GitHub» на экране гостя начинает OAuth', async ({ app, page }) => {
    await app.open('guest');

    await expectGithubRedirect(page, () => page.locator('#main-github-login-btn').click());
  });

  test('E2E-GUEST-04: гость не может открыть каталог правил', async ({ app, header }) => {
    await app.open('guest');

    // Текущее правило доступа: каталог открывается только после входа
    // (app.js: `if (!auth.isLoggedIn) return`). Если каталог решат сделать публичным,
    // тест нужно инвертировать — это продуктовое решение, а не дефект.
    await header.navRules.click();

    await expect(app.rulesCatalogView).toBeHidden();
    await expect(app.guestView).toBeVisible();
  });

  test('E2E-GUEST-05: «Новая проверка» для гостя уводит в GitHub OAuth', async ({ app, header, page }) => {
    await app.open('guest');

    await expectGithubRedirect(page, () => header.navNewCheck.click());
  });
});
