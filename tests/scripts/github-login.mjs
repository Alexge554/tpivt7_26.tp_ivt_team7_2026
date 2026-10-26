import { existsSync, mkdirSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { config as loadEnv } from 'dotenv';
import { chromium } from '@playwright/test';

/**
 * Одноразовый ручной вход тестовым GitHub-аккаунтом.
 * Открывает окно браузера, ждёт появления cookie сессии и сохраняет storageState,
 * который потом используют API-тесты (пароль в тестах не нужен).
 *
 * Запуск: npm run oauth:login
 * Проверка настроек без запуска окна: node ./scripts/github-login.mjs --check
 */
const testsRoot = resolve(dirname(fileURLToPath(import.meta.url)), '..');
loadEnv({ path: resolve(testsRoot, '.env') });

const apiOrigin = (process.env.API_URL ?? 'http://localhost:8080').replace(/\/+$/, '');
const storageStatePath = resolve(testsRoot, process.env.GITHUB_TEST_STORAGE_STATE ?? '.auth/github.json');
const timeoutMs = Number(process.env.OAUTH_LOGIN_TIMEOUT_MS ?? 300_000);
const checkOnly = process.argv.includes('--check');
const autoLogin = process.argv.includes('--auto');
const login = process.env.GITHUB_TEST_LOGIN ?? '';
const password = process.env.GITHUB_TEST_PASSWORD ?? '';

if (checkOnly) {
  console.log(`API_URL: ${apiOrigin}`);
  console.log(`storageState: ${storageStatePath}${existsSync(storageStatePath) ? ' (уже есть)' : ' (ещё нет)'}`);
  console.log(`GITHUB_TEST_LOGIN: ${login ? 'задан' : 'не задан'}`);
  console.log(`GITHUB_TEST_PASSWORD: ${password ? 'задан' : 'не задан'}`);
  console.log(`OAuth App callback должен быть: ${apiOrigin}/login/oauth2/code/github`);
  process.exit(0);
}

if (autoLogin && (!login || !password)) {
  throw new Error('Для --auto нужны GITHUB_TEST_LOGIN и GITHUB_TEST_PASSWORD в tests/.env');
}

const browser = await chromium.launch({ headless: autoLogin });
const context = await browser.newContext();
const page = await context.newPage();

/** Cookie приложения; в браузере она HttpOnly, поэтому читаем через context.cookies(). */
const sessionCookie = async () => (await context.cookies(apiOrigin))
  .find((cookie) => cookie.name === 'autoreview_session');

/** Автоматический вход по логину/паролю; при 2FA/CAPTCHA выбрасывает понятную ошибку. */
async function signInAutomatically() {
  for (let attempt = 0; attempt < 4; attempt += 1) {
    if (await sessionCookie()) return;

    const loginField = page.locator('input#login_field, input[name="login"]');
    if (await loginField.count()) {
      await loginField.first().fill(login);
      await page.locator('input#password, input[name="password"]').first().fill(password);
      await page.locator('input[type="submit"][name="commit"], button[type="submit"]').first().click();
      await page.waitForLoadState('domcontentloaded');
      continue;
    }

    if (await page.locator('#app_totp, input[name="otp"], input[autocomplete="one-time-code"]').count()) {
      throw new Error(
        'GitHub просит 2FA/код подтверждения. Запустите без --auto и войдите вручную: npm run oauth:login',
      );
    }

    const authorize = page.getByRole('button', { name: /authorize|разрешить/i });
    if (await authorize.count()) {
      await authorize.first().click();
      await page.waitForLoadState('domcontentloaded');
      continue;
    }

    await new Promise((resolveDelay) => setTimeout(resolveDelay, 1_000));
  }
}

try {
  console.log(`Открываю ${apiOrigin}/oauth2/authorization/github`);
  await page.goto(`${apiOrigin}/oauth2/authorization/github`, { waitUntil: 'domcontentloaded' });

  if (autoLogin) {
    console.log('Автоматический вход тестовым GitHub-аккаунтом...');
    await signInAutomatically();
  } else {
    console.log('Войдите тестовым GitHub-аккаунтом и подтвердите доступ приложения (окно закроется само).');
  }

  const deadline = Date.now() + timeoutMs;
  let cookie;
  while (Date.now() < deadline) {
    cookie = await sessionCookie();
    if (cookie) break;
    await new Promise((resolveDelay) => setTimeout(resolveDelay, 1_000));
  }

  if (!cookie) {
    throw new Error(
      `Сессия не появилась за ${Math.round(timeoutMs / 1000)} c. Текущий URL: ${page.url()}. ` +
      'Проверьте callback OAuth App и что backend запущен.',
    );
  }

  mkdirSync(dirname(storageStatePath), { recursive: true });
  await context.storageState({ path: storageStatePath });

  console.log(`Готово. storageState сохранён: ${storageStatePath}`);
  console.log(
    `autoreview_session: HttpOnly=${cookie.httpOnly}, SameSite=${cookie.sameSite}, ` +
    `Path=${cookie.path}, Secure=${cookie.secure}, Domain=${cookie.domain}`,
  );
  console.log('Теперь можно запускать: npm run test:api');
} finally {
  await browser.close();
}
