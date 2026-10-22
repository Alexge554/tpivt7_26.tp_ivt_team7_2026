import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { config as loadEnv } from 'dotenv';

/**
 * .env читаем строго из tests/, а не из текущего каталога.
 * Иначе запуск из корня (npx playwright test --config tests/playwright.config.ts)
 * подхватил бы корневой .env с docker-хостом db и тесты ушли бы в другую БД/окружение.
 */
const testsRoot = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const envPath = resolve(testsRoot, '.env');
const envResult = loadEnv({ path: envPath });
if (envResult.error) {
  console.warn(`[config] ${envPath} не найден — используются значения по умолчанию (см. tests/.env.example)`);
}

const env = (name: string, fallback: string): string => process.env[name] ?? fallback;

/** Число из окружения: значение обязано быть конечным числом, иначе — понятная ошибка */
const num = (name: string, fallback: number): number => {
  const raw = process.env[name];
  if (raw === undefined) return fallback;
  const value = Number(raw);
  if (!Number.isFinite(value)) {
    throw new Error("[config] " + name + "=\"" + raw + "\" не является числом — исправьте .env");
  }
  return value;
};

/** Лимит поля: положительное целое, min <= max. Некорректная конфигурация — ошибка, а не молчаливый fallback */
const limit = (minName: string, maxName: string, minFallback: number, maxFallback: number) => {
  const min = num(minName, minFallback);
  const max = num(maxName, maxFallback);
  for (const pair of [[minName, min], [maxName, max]] as const) {
    const valueName = pair[0]; const value = pair[1];
    if (!Number.isInteger(value) || value <= 0) {
      throw new Error("[config] " + valueName + "=" + value + " должно быть положительным целым");
    }
  }
  if (min > max) {
    throw new Error("[config] " + minName + "=" + min + " больше " + maxName + "=" + max + " — проверьте .env");
  }
  return { min: min, max: max };
};

/**
 * JDBC- или PostgreSQL-URL → параметры подключения.
 * API-тесты готовят сессию напрямую в БД: вход через GitHub OAuth в тестах не воспроизвести
 * (нужны реальный аккаунт и сеть), а без действующей сессии половину контракта не проверить.
 */
function database(raw: string): { host: string; port: number; name: string } {
  const normalized = raw.trim().replace(/^jdbc:/, '');
  let url: URL;
  try {
    url = new URL(normalized);
  } catch {
    throw new Error(`[config] DB_URL="${raw}" не похож на jdbc:postgresql://host:port/db`);
  }
  const name = decodeURIComponent(url.pathname.replace(/^\/+/, ''));
  if (!name) {
    throw new Error('[config] в DB_URL не указано имя базы');
  }
  return { host: url.hostname || 'localhost', port: url.port ? Number(url.port) : 5432, name };
}

const apiOrigin = env('API_URL', 'http://localhost:8080').replace(/\/+$/, '');
const databaseUrl = env('DB_URL', 'postgresql://localhost:5432/autoreview');

export const config = {
  // Веб-интерфейс (E2E-тесты).
  baseUrl: env('BASE_URL', 'http://localhost:3000'),

  // Backend: origin без /api/v1 — именно так его видит браузер.
  apiOrigin,
  apiBasePath: '/api/v1',
  apiUrl: `${apiOrigin}/api/v1`,

  // CORS: должен совпадать с FRONTEND_ORIGIN запущенного backend.
  frontendOrigin: env('FRONTEND_ORIGIN', 'http://localhost:3000'),

  // Настройки cookie и перехода после неудачного OAuth — нужны для проверки контракта.
  sessionCookieSecure: env('SESSION_COOKIE_SECURE', 'false') === 'true',
  loginFailureUrl: env('LOGIN_FAILURE_URL', '/login?error'),
  loginSuccessUrl: env('LOGIN_SUCCESS_URL', '/health'),

  // Тестовый GitHub-аккаунт для настоящего OAuth-входа (см. tests/README.md).
  // Пароль — только локально в tests/.env; предпочтительно storageState из `npm run oauth:login`.
  github: {
    login: env('GITHUB_TEST_LOGIN', ''),
    password: env('GITHUB_TEST_PASSWORD', ''),
    storageState: resolve(testsRoot, env('GITHUB_TEST_STORAGE_STATE', '.auth/github.json')),
  },

  // Доступ к БД для подготовки сессий. Адрес — тот, что виден с машины тестов
  // (для docker compose это localhost:5432, а не docker-хост db).
  // Значения по умолчанию совпадают с docker-compose.yml (только для локальной разработки).
  db: {
    ...database(databaseUrl),
    user: env('DB_USERNAME', 'autoreview_app'),
    password: env('DB_PASSWORD', 'AutoReview_dev_2026!'),
    ssl: env('DB_SSL', 'false') === 'true',
    // Тесты пишут в БД (готовят сессии). По умолчанию разрешаем запись только в локальную
    // или *test*/*dev* базу; для осознанной записи в другую — DB_ALLOW_WRITES=true.
    allowWrites: env('DB_ALLOW_WRITES', 'false') === 'true',
  },

  // true, когда эндпоинты готовы: включает E2E-тесты, зависящие от бэкенда.
  // API-тесты этот флаг не используют: им нужен запущенный backend, иначе они падают.
  backendReady: env('BACKEND_READY', 'false') === 'true',

  // Лимиты формы регистрации — используются только устаревшими E2E-тестами
  // (в API регистрации с паролем нет, вход только через GitHub OAuth).
  // TODO: уточнить у аналитика (у GitHub логин не длиннее 39 символов)
  limits: {
    login: limit('LOGIN_MIN', 'LOGIN_MAX', 1, 39),
    password: limit('PASSWORD_MIN', 'PASSWORD_MAX', 8, 64),
  },
} as const;
