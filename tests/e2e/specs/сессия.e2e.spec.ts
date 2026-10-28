import { config } from '../../shared/config';
import { setSessionCookie } from '../support/окружение';
import { expect, test } from '../fixtures';

/**
 * Проверка стартовой сессии: frontend вызывает GET /auth/me, backend проверяет
 * cookie, а интерфейс показывает либо рабочую область, либо экран входа.
 * Сессии создаются напрямую в БД с теми же правилами, что у backend.
 */
test.describe('E2E: проверка сессии', () => {
  test('E2E-AUTH-01: действующая сессия открывает рабочую область и профиль', async ({
    app, header, newCheck, login,
  }) => {
    const { user } = await login();
    const { me } = await app.open('authenticated');

    expect(me.status(), 'действующая сессия должна давать 200').toBe(200);

    // Браузер реально прочитал ответ: CORS с credentials настроен
    expect(me.headers()['access-control-allow-origin']).toBe(new URL(config.baseUrl).origin);
    expect(me.headers()['access-control-allow-credentials']).toBe('true');

    await expect(header.userLogin).toHaveText(user.login);
    await expect(header.userWrapper).toBeVisible();
    await expect(header.projectsWrapper).toBeVisible();
    await expect(header.guestLoginButton).toBeHidden();

    await expect(app.newCheckView).toBeVisible();
    await expect(newCheck.guestBanner).toBeHidden();
    await expect(newCheck.projectSelectCard).toBeVisible();
    await expect(newCheck.startCheckButton).toHaveText('Запустить проверку');
  });

  test('E2E-AUTH-02: истёкшая сессия не пускает в интерфейс', async ({ app, header, login }) => {
    await login({}, { expiresInSeconds: -60 });

    const { me } = await app.open('guest');

    expect(me.status(), 'истёкшая сессия должна давать 401').toBe(401);
    await expect(app.guestView).toBeVisible();
    await expect(app.newCheckView).toBeHidden();
    await expect(header.userWrapper).toBeHidden();
    await expect(header.guestLoginButton).toBeVisible();
  });

  test('E2E-AUTH-03: отозванная сессия не пускает в интерфейс', async ({ app, header, login }) => {
    await login({}, { revoked: true });

    const { me } = await app.open('guest');

    expect(me.status(), 'отозванная сессия должна давать 401').toBe(401);
    await expect(app.guestView).toBeVisible();
    await expect(header.userWrapper).toBeHidden();
  });

  test('E2E-AUTH-04: неизвестный токен в cookie не пускает в интерфейс', async ({ app, context, header }) => {
    await setSessionCookie(context, 'f'.repeat(64));

    const { me } = await app.open('guest');

    expect(me.status(), 'токена нет в БД — backend должен вернуть 401').toBe(401);
    await expect(app.guestView).toBeVisible();
    await expect(header.userWrapper).toBeHidden();
  });
});
