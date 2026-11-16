import { existsSync } from 'node:fs';
import type { Browser, BrowserContext, Page } from '@playwright/test';
import { config } from '../../shared/config';
import { SESSION_COOKIE_NAME } from './константы';

export type GithubAuthMode = 'storage-state' | 'password' | 'none';

/**
 * Как тесты получают настоящую GitHub-сессию:
 *  - storage-state — сохранённый после ручного входа браузерный профиль (`npm run oauth:login`);
 *  - password — автоматический вход по GITHUB_TEST_LOGIN/GITHUB_TEST_PASSWORD;
 *  - none — тестового аккаунта нет, реальные OAuth-тесты пропускаются.
 */
export function githubAuthMode(): GithubAuthMode {
  if (existsSync(config.github.storageState)) return 'storage-state';
  if (config.github.login && config.github.password) return 'password';
  return 'none';
}

export function hasGithubAuth(): boolean {
  return githubAuthMode() !== 'none';
}

/** Подсказка для skip-сообщения и ошибок. */
export function githubAuthHint(): string {
  return [
    'Нет тестового GitHub-аккаунта:',
    `положите логин/пароль в tests/.env (GITHUB_TEST_LOGIN/GITHUB_TEST_PASSWORD)`,
    `или выполните "npm run oauth:login" (сохранит ${config.github.storageState}).`,
  ].join(' ');
}

export interface GithubSession {
  context: BrowserContext;
  /** Токен сессии приложения из настоящего OAuth-входа */
  token: string;
  /** GitHub-логин, который backend сохранил в профиле */
  login: string;
  /** Куда браузер пришёл после успешного входа (LOGIN_SUCCESS_URL) */
  finalUrl: string;
  close(): Promise<void>;
}

/**
 * Проходит настоящий вход через GitHub в браузере и возвращает сессию приложения.
 * Работает и по сохранённому storageState, и по логину/паролю из env.
 */
export async function openGithubSession(browser: Browser): Promise<GithubSession> {
  const mode = githubAuthMode();
  if (mode === 'none') {
    throw new Error(githubAuthHint());
  }

  const context = await browser.newContext(
    mode === 'storage-state' ? { storageState: config.github.storageState } : {},
  );

  try {
    // storageState может содержать прошлую сессию приложения: убираем её,
    // чтобы тест проверял именно свежую выдачу cookie после входа
    await context.clearCookies({ name: SESSION_COOKIE_NAME });

    const page = await context.newPage();
    try {
      await page.goto(`${config.apiOrigin}/oauth2/authorization/github`, { waitUntil: 'domcontentloaded' });
    } catch (error) {
      // Если backend успел выдать сессию, а упал только переход на LOGIN_SUCCESS_URL — это не провал входа
      const token = await waitForSessionToken(context, 5_000);
      if (!token) {
        throw new Error(
          `Не удалось открыть ${config.apiOrigin}/oauth2/authorization/github: ${(error as Error).message}. ` +
          'Проверьте, что backend запущен, а LOGIN_SUCCESS_URL доступен.',
        );
      }
    }
    await completeOauthFlow(page);

    const token = await waitForSessionToken(context);
    if (!token) {
      throw new Error(`OAuth завершился без cookie ${SESSION_COOKIE_NAME}. Текущий URL: ${page.url()}`);
    }

    return {
      context,
      token,
      login: await readLogin(context) ?? config.github.login,
      finalUrl: page.url(),
      close: () => context.close(),
    };
  } catch (error) {
    await context.close();
    throw error;
  }
}

async function completeOauthFlow(page: Page): Promise<void> {
  // GitHub может показать вход, 2FA, экран согласия или сразу вернуть на backend —
  // поэтому проходим шаги в цикле, пока не появится cookie сессии.
  for (let attempt = 0; attempt < 4; attempt += 1) {
    if (await sessionToken(page.context())) return;

    const loginField = page.locator('input#login_field, input[name="login"]');
    if (await loginField.count()) {
      if (!config.github.login || !config.github.password) {
        throw new Error(
          `GitHub требует вход, а GITHUB_TEST_LOGIN/GITHUB_TEST_PASSWORD не заданы. ${githubAuthHint()}`,
        );
      }

      await loginField.first().fill(config.github.login);
      await page.locator('input#password, input[name="password"]').first().fill(config.github.password);
      await page.locator('input[type="submit"][name="commit"], button[type="submit"]').first().click();
      await page.waitForLoadState('domcontentloaded');
      continue;
    }

    if (await page.locator('#app_totp, input[name="otp"], input[autocomplete="one-time-code"]').count()) {
      throw new Error(
        'GitHub просит 2FA/код подтверждения — автоматический вход невозможен. ' +
        'Войдите вручную через `npm run oauth:login` и используйте storageState.',
      );
    }

    const authorize = page.getByRole('button', { name: /authorize|разрешить/i });
    if (await authorize.count()) {
      await authorize.first().click();
      await page.waitForLoadState('domcontentloaded');
      continue;
    }

    const error = page.locator('.flash-error, [role="alert"], #error');
    if (await error.count()) {
      const message = (await error.first().innerText()).trim();
      throw new Error(`GitHub не пустил тестовый аккаунт: ${message}`);
    }

    if (await waitForSessionToken(page.context(), 5_000)) return;
  }

  if (!(await sessionToken(page.context()))) {
    const body = await page.locator('body').innerText().catch(() => '');
    const callbackMismatch = /redirect_uri|callback url|callback URL/i.test(body);
    throw new Error(
      `Не удалось завершить OAuth (возможно, CAPTCHA/новое устройство). Текущий URL: ${page.url()}. ` +
      (callbackMismatch
        ? 'Похоже, не совпадает callback URL OAuth App: укажите ' +
          `${config.apiOrigin}/login/oauth2/code/github. `
        : '') +
      'Войдите вручную через `npm run oauth:login`.',
    );
  }
}

async function sessionToken(context: BrowserContext): Promise<string | undefined> {
  const cookies = await context.cookies(config.apiOrigin);
  const value = cookies.find((cookie) => cookie.name === SESSION_COOKIE_NAME)?.value;
  return value || undefined;
}

async function waitForSessionToken(
  context: BrowserContext,
  timeoutMs = 60_000,
): Promise<string | undefined> {
  const deadline = Date.now() + timeoutMs;

  do {
    const token = await sessionToken(context);
    if (token) return token;
    if (Date.now() >= deadline) break;
    await new Promise((resolve) => setTimeout(resolve, 500));
  } while (Date.now() <= deadline);

  return undefined;
}

/** Логин из профиля backend — реальный GitHub-логин, даже если вход был по email. */
async function readLogin(context: BrowserContext): Promise<string | undefined> {
  const response = await context.request.get(`${config.apiUrl}/me`);
  if (!response.ok()) return undefined;

  const body = await response.json() as { user?: { login?: unknown } | null };
  return typeof body.user?.login === 'string' ? body.user.login : undefined;
}
