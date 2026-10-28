import { ApiClient } from '../../api/clients/клиент-api';
import { SESSION_COOKIE_NAME } from '../../api/support/константы';
import { config } from '../../shared/config';
import { expect, test } from '../fixtures';

/** Проверяет сессию на backend независимо от браузера: тот же токен, чистый cookie-jar. */
async function expectSessionStatus(token: string, status: number): Promise<void> {
  const client = await ApiClient.create({ sessionToken: token });
  try {
    const response = await client.get('/auth/me');
    expect(response.status, `сессия ${token.slice(0, 8)}… на /auth/me`).toBe(status);
  } finally {
    await client.dispose();
  }
}

test.describe('E2E: выход из системы', () => {
  test('E2E-LOGOUT-01: выход отзывает сессию, очищает cookie и возвращает экран гостя', async ({
    app, header, context, authenticated,
  }) => {
    const response = await header.logout();

    expect(response.status(), 'backend отзывает сессию и отвечает 204').toBe(204);

    await expect(app.guestView).toBeVisible();
    await expect(app.newCheckView).toBeHidden();
    await expect(header.guestLoginButton).toBeVisible();
    await expect(header.userWrapper).toBeHidden();

    const cookies = await context.cookies(config.apiOrigin);
    expect(
      cookies.find((cookie) => cookie.name === SESSION_COOKIE_NAME),
      'backend должен удалить cookie сессии',
    ).toBeUndefined();

    // Интерфейс мог просто спрятать кнопки — проверяем, что сессия действительно отозвана
    await expectSessionStatus(authenticated.token, 401);

    // Перезагрузка не должна возвращать пользователя
    const { me } = await app.reload('guest');
    expect(me.status()).toBe(401);
    await expect(app.guestView).toBeVisible();
  });

  test('E2E-LOGOUT-02: выход отзывает только текущую сессию', async ({
    app, header, login, sessions,
  }) => {
    const { user, token } = await login();
    const otherToken = await sessions.createSession(user);

    await app.open('authenticated');
    expect((await header.logout()).status()).toBe(204);

    await expectSessionStatus(token, 401);
    await expectSessionStatus(otherToken, 200);
  });
});
