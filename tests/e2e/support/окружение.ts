import { BrowserContext } from '@playwright/test';
import { config } from '../../shared/config';
import { SESSION_COOKIE_NAME } from '../../api/support/константы';

/**
 * Ранняя проверка конфигурации E2E.
 *
 * Без неё типичные ошибки окружения выглядят как «пользователь не вошёл»:
 *  - BASE_URL и API_URL на разных хостах (localhost и 127.0.0.1 — разные сайты
 *    для SameSite, cookie сессии просто не отправится);
 *  - FRONTEND_ORIGIN не совпадает с origin фронтенда — backend отклонит CORS,
 *    а fetch в браузере молча вернёт null.
 */
export function assertE2EEnvironment(): void {
  const web = new URL(config.baseUrl);
  const api = new URL(config.apiOrigin);
  const frontend = new URL(config.frontendOrigin);

  if (api.origin !== 'http://localhost:8080') {
    throw new Error(
      '[e2e] текущий frontend использует http://localhost:8080. ' +
      'Запустите backend на этом адресе и задайте API_URL=http://localhost:8080.',
    );
  }

  if (web.hostname !== api.hostname) {
    throw new Error(
      `[e2e] BASE_URL (${config.baseUrl}) и API_URL (${config.apiOrigin}) должны использовать один хост: ` +
      'cookie сессии не отправляется между localhost и 127.0.0.1 (разные сайты для SameSite).',
    );
  }

  if (web.origin !== frontend.origin) {
    throw new Error(
      `[e2e] FRONTEND_ORIGIN (${config.frontendOrigin}) должен совпадать с origin BASE_URL (${web.origin}): ` +
      'backend разрешает CORS только для FRONTEND_ORIGIN.',
    );
  }
}

/**
 * Подкладывает браузеру cookie сессии, созданной напрямую в БД.
 * Cookie host-only (без Domain) и SameSite=Lax — как её выдаёт backend.
 */
export async function setSessionCookie(context: BrowserContext, token: string): Promise<void> {
  await context.addCookies([{
    name: SESSION_COOKIE_NAME,
    value: token,
    domain: new URL(config.apiOrigin).hostname,
    path: '/',
    httpOnly: true,
    secure: false,
    sameSite: 'Lax',
  }]);
}
