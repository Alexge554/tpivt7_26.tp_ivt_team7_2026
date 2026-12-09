import { createHash, randomBytes, randomInt } from 'node:crypto';
import { Pool } from 'pg';
import type { QueryResult, QueryResultRow } from 'pg';
import { config } from '../../shared/config';

export interface TestUser {
  id: string;
  login: string;
  name: string | null;
  avatarUrl: string | null;
}

export interface TestSession {
  user: TestUser;
  token: string;
}

export type TestUserOverrides = Partial<TestUser> & { githubId?: number };

export interface SessionOptions {
  /** Отрицательное значение — сессия уже истекла (гостевой ответ /me) */
  expiresInSeconds?: number;
  /** true — сессия отозвана, как после выхода */
  revoked?: boolean;
}

/** SHA-256 в hex — ровно то, что backend хранит в sessions.token_hash (core: SessionTokenService). */
export function sessionTokenHash(token: string): string {
  return createHash('sha256').update(token).digest('hex');
}

/** Логин в формате GitHub: строчные буквы, цифры и дефис, не длиннее 39 символов. */
function uniqueLogin(): string {
  return `api-test-${Date.now().toString(36)}-${randomBytes(3).toString('hex')}`;
}

/**
 * Пул создаётся лениво (класс Pool не открывает соединение до первого запроса):
 * тесты без сессий (доступность, CSRF, CORS, OAuth, контракт) БД не требуют.
 * Владеет пулом worker-scoped фикстура, она же закрывает его после прогона.
 */
export function createPool(): Pool {
  const pool = new Pool({
    host: config.db.host,
    port: config.db.port,
    database: config.db.name,
    user: config.db.user,
    password: config.db.password,
    ssl: config.db.ssl ? { rejectUnauthorized: false } : undefined,
    max: 2,
    // Иначе при «тихо» недоступной БД тест висит до общего таймаута Playwright
    connectionTimeoutMillis: 5_000,
    idleTimeoutMillis: 30_000,
  });

  // Без обработчика оборванное простаивающее соединение роняет worker unhandled-ошибкой
  pool.on('error', (error) => {
    console.warn(`[api][db] ошибка простаивающего соединения: ${error.message}`);
  });

  return pool;
}

/** Коды сетевых ошибок Node/pg: это не SQL и не схема. */
const NETWORK_ERROR_CODES = new Set([
  'ECONNREFUSED', 'ENOTFOUND', 'ETIMEDOUT', 'ECONNRESET', 'EAI_AGAIN',
  'EPIPE', 'EHOSTUNREACH', 'ENETUNREACH', 'ENETDOWN', 'ECONNABORTED',
]);

/** Ошибка подключения/аутентификации, а не SQL (constraint, отсутствующая колонка и т.п.). */
function isConnectionError(error: unknown): boolean {
  const { code, message = '' } = error as { code?: string; message?: string };
  if (code && NETWORK_ERROR_CODES.has(code)) return true;
  if (!code) {
    // В pg ошибки без SQLSTATE обычно сетевые, но не помечаем сетевой любую ошибку
    return /connect|network|timeout|socket|closed/i.test(message);
  }
  return code.startsWith('08')
    || ['28P01', '28000', '3D000', '57P03', '53300'].includes(code);
}

const LOCAL_DB_HOSTS = new Set(['localhost', '127.0.0.1', '::1']);

/**
 * Защита от записи в чужую/прод-БД: тесты делают INSERT/DELETE.
 * Разрешаем только локальную БД или имя, содержащее test/dev, иначе — явный DB_ALLOW_WRITES=true.
 */
function assertWritableDatabase(): void {
  if (config.db.allowWrites) return;
  if (LOCAL_DB_HOSTS.has(config.db.host) || /(test|dev)/i.test(config.db.name)) return;

  throw new Error(
    `[api] БД ${config.db.user}@${config.db.host}:${config.db.port}/${config.db.name} не похожа на тестовую — ` +
    `запись запрещена. Направьте DB_URL на локальную/тестовую базу или задайте DB_ALLOW_WRITES=true, если это осознанно.`,
  );
}

/** Уборка «мусора» от прерванных прогонов выполняется один раз на worker. */
let staleUsersSwept = false;

/**
 * Готовит пользователей и сессии напрямую в БД и удаляет их после теста.
 *
 * Зачем БД, а не API: единственный способ получить сессию в backend — GitHub OAuth.
 * Тестам нужна действующая (а также истёкшая и отозванная) сессия, поэтому строка
 * sessions создаётся SQL-ом — так же, как это делает GithubAuthenticationSuccessHandler.
 * Токен и его хэш считаются по тем же правилам, что в SessionTokenService.
 */
export class SessionFactory {
  private readonly createdUsers = new Set<string>();

  constructor(private readonly pool: Pool) {
    assertWritableDatabase();
  }

  /** Пользователь с профилем; name/avatarUrl можно переопределить, в том числе на null. */
  async createUser(overrides: TestUserOverrides = {}): Promise<TestUser> {
    await this.sweepStaleUsers();

    const login = overrides.login ?? uniqueLogin();
    const name = overrides.name === undefined ? 'API Тестовый Пользователь' : overrides.name;
    const avatarUrl = overrides.avatarUrl === undefined
      ? 'https://avatars.example/api-test.png'
      : overrides.avatarUrl;

    const result = await this.query<{ id: string; login: string; name: string | null; avatar_url: string | null }>(
      `insert into users (github_id, login, name, avatar_url)
       values ($1, $2, $3, $4)
       returning id, login, name, avatar_url`,
      // Диапазон выше реальных GitHub ID, чтобы не пересечься с данными разработчика
      [overrides.githubId ?? randomInt(1_000_000_000_000, 280_000_000_000_000), login, name, avatarUrl],
    );

    const row = result.rows[0];
    if (!row) {
      throw new Error('[api] insert into users не вернул созданную строку');
    }

    this.createdUsers.add(row.id);
    return { id: row.id, login: row.login, name: row.name, avatarUrl: row.avatar_url };
  }

  /** Действующая, истёкшая или отозванная сессия пользователя. Возвращает исходный токен. */
  async createSession(user: TestUser, options: SessionOptions = {}): Promise<string> {
    const token = randomBytes(32).toString('hex');
    const expiresAt = new Date(Date.now() + (options.expiresInSeconds ?? 3600) * 1000);
    // Даже истёкшая сессия должна быть создана раньше своего срока окончания.
    const createdAt = new Date(Math.min(Date.now(), expiresAt.getTime() - 1000));
    const revokedAt = options.revoked ? new Date() : null;

    await this.query(
      `insert into sessions (user_id, token_hash, created_at, expires_at, revoked_at)
       values ($1, $2, $3, $4, $5)`,
      [user.id, sessionTokenHash(token), createdAt, expiresAt, revokedAt],
    );

    return token;
  }

  /** Пользователь + действующая сессия — обычное предусловие для тестов /me и logout. */
  async createActiveSession(
    overrides: TestUserOverrides = {},
    options: SessionOptions = {},
  ): Promise<TestSession> {
    const user = await this.createUser(overrides);
    const token = await this.createSession(user, options);
    return { user, token };
  }

  /** Срок действия сессии из БД: нужен, чтобы проверить, что запросы его не продлевают. */
  async sessionExpiresAt(token: string): Promise<Date> {
    const result = await this.query<{ expires_at: Date }>(
      'select expires_at from sessions where token_hash = $1',
      [sessionTokenHash(token)],
    );

    const row = result.rows[0];
    if (!row) {
      throw new Error('[api] сессия не найдена в БД — предусловие теста нарушено');
    }

    return row.expires_at;
  }

  /**
   * Есть ли строка sessions с указанным значением token_hash.
   * Нужно, чтобы отличить «в БД лежит SHA-256 токена» от «в БД лежит сырой токен».
   */
  async hasSessionWithHashValue(value: string): Promise<boolean> {
    const result = await this.query<{ exists: boolean }>(
      'select exists(select 1 from sessions where token_hash = $1) as exists',
      [value],
    );

    return result.rows[0]?.exists === true;
  }

  /**
   * Удаляет созданных пользователей (sessions удаляются каскадом).
   * Ошибки очистки не пробрасываем, чтобы не ронять тест, но логируем: иначе строки
   * будут незаметно накапливаться в БД между прогонами.
   */
  async cleanup(): Promise<void> {
    if (this.createdUsers.size === 0) return;

    const ids = [...this.createdUsers];
    this.createdUsers.clear();

    try {
      await this.query('delete from users where id = any($1::uuid[])', [ids]);
    } catch (error) {
      console.warn(`[api][cleanup] не удалось удалить тестовых пользователей: ${(error as Error).message}`);
    }
  }

  /**
   * Один раз за worker убирает тестовые данные, оставшиеся от прерванных прогонов
   * (cleanup не переживает kill процесса). Трогает только логины нашего префикса и старше суток.
   */
  private async sweepStaleUsers(): Promise<void> {
    if (staleUsersSwept) return;
    staleUsersSwept = true;

    try {
      await this.query(
        `delete from users where login like 'api-test-%' and created_at < now() - interval '1 day'`,
        [],
      );
    } catch (error) {
      console.warn(`[api][db] не удалось удалить старые тестовые данные: ${(error as Error).message}`);
    }
  }

  private async query<T extends QueryResultRow>(text: string, values: unknown[]): Promise<QueryResult<T>> {
    try {
      return await this.pool.query<T>(text, values);
    } catch (error) {
      const message = (error as Error).message;

      if (isConnectionError(error)) {
        throw new Error(
          `[api] нет доступа к БД ${config.db.user}@${config.db.host}:${config.db.port}/${config.db.name}: ${message}. ` +
          `Проверьте DB_URL, DB_USERNAME, DB_PASSWORD в tests/.env (адрес должен быть виден с машины тестов).`,
        );
      }

      // Остальные ошибки — про SQL/схему: подсказка про пароль только запутает
      const code = (error as { code?: string }).code ?? 'unknown';
      throw new Error(`[api] SQL error ${code}: ${message}. Запрос: ${text}`);
    }
  }
}
