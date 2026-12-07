import { request } from '@playwright/test';
import type { APIRequestContext, APIResponse } from '@playwright/test';
import { config } from '../../shared/config';
import { SESSION_COOKIE_NAME } from '../support/константы';

/** Разобранный Set-Cookie — ровно то, что пришло в ответе backend. */
export interface SetCookie {
  name: string;
  value: string;
  maxAge?: number;
  path?: string;
  domain?: string;
  httpOnly: boolean;
  secure: boolean;
  sameSite?: string;
}

export interface ApiResponse {
  status: number;
  /** JSON, если backend ответил JSON; иначе текст; undefined для ответа без тела (204) */
  data: unknown;
  /** Заголовки в нижнем регистре (Playwright склеивает одноимённые) */
  headers: Record<string, string>;
  contentType: string;
  setCookies: SetCookie[];
}

export interface RequestOptions {
  headers?: Record<string, string>;
  data?: Record<string, unknown>;
  /** 0 — не следовать редиректу: нужно для OAuth, где Location ведёт на github.com */
  maxRedirects?: number;
}

/** Разбирает один Set-Cookie; атрибуты, которые не проверяются, просто игнорируются. */
function parseSetCookie(raw: string): SetCookie {
  const parts = raw.split(';').map((part) => part.trim());
  const pair = parts[0] ?? '';
  const firstSeparator = pair.indexOf('=');

  const cookie: SetCookie = {
    name: firstSeparator === -1 ? pair : pair.slice(0, firstSeparator),
    value: firstSeparator === -1 ? '' : pair.slice(firstSeparator + 1),
    httpOnly: false,
    secure: false,
  };

  for (const attribute of parts.slice(1)) {
    const separator = attribute.indexOf('=');
    const name = (separator === -1 ? attribute : attribute.slice(0, separator)).toLowerCase();
    const value = separator === -1 ? '' : attribute.slice(separator + 1);

    if (name === 'max-age') cookie.maxAge = Number(value);
    else if (name === 'path') cookie.path = value;
    else if (name === 'domain') cookie.domain = value;
    else if (name === 'httponly') cookie.httpOnly = true;
    else if (name === 'secure') cookie.secure = true;
    else if (name === 'samesite') cookie.sameSite = value;
  }

  return cookie;
}

/**
 * Тонкая обёртка над request-контекстом Playwright.
 *
 * У каждого клиента свой cookie-jar: сессия (`autoreview_session`) и CSRF (`XSRF-TOKEN`)
 * ходят в cookie, поэтому клиент — это «браузер», а не просто HTTP-метод.
 * Никаких assertions внутри нет: ожидания пишутся в спеках.
 */
export class ApiClient {
  private readonly children: ApiClient[] = [];

  private constructor(
    private readonly context: APIRequestContext,
    readonly origin: string,
  ) {}

  /**
   * Новый клиент с чистым cookie-jar.
   * sessionToken позволяет начать с уже выданной сессией (см. SessionFactory).
   */
  static async create(options: { origin?: string; sessionToken?: string } = {}): Promise<ApiClient> {
    const origin = options.origin ?? config.apiOrigin;
    // URL.hostname для IPv6 возвращает '[::1]' со скобками — в cookie-domain скобки недопустимы
    const cookieDomain = new URL(origin).hostname.replace(/^\[|\]$/g, '');

    const context = await request.newContext({
      baseURL: origin,
      ignoreHTTPSErrors: true,
      storageState: options.sessionToken
        ? {
            cookies: [{
              name: SESSION_COOKIE_NAME,
              value: options.sessionToken,
              domain: cookieDomain,
              path: '/',
              expires: -1,
              httpOnly: true,
              // Cookie внедряется тестом, а не приходит от backend: флаг Secure здесь не нужен
              // (иначе Playwright не отправит её по HTTP). Secure реальной cookie проверяется
              // в тестах CSRF и выхода по Set-Cookie backend.
              secure: false,
              sameSite: 'Lax' as const,
            }],
            origins: [],
          }
        : undefined,
    });

    return new ApiClient(context, origin);
  }

  /** Тот же backend, но отдельный cookie-jar с указанным токеном сессии. */
  async withSession(token: string): Promise<ApiClient> {
    const client = await ApiClient.create({ origin: this.origin, sessionToken: token });
    this.children.push(client);
    return client;
  }

  async dispose(): Promise<void> {
    for (const child of this.children.splice(0)) {
      await child.dispose();
    }
    await this.context.dispose();
  }

  /** GET под /api/v1 */
  get(path: string, options: RequestOptions = {}): Promise<ApiResponse> {
    return this.send('GET', `${config.apiBasePath}${path}`, options);
  }

  /** POST под /api/v1 */
  post(path: string, options: RequestOptions = {}): Promise<ApiResponse> {
    return this.send('POST', `${config.apiBasePath}${path}`, options);
  }

  /** PUT под /api/v1 */
  put(path: string, options: RequestOptions = {}): Promise<ApiResponse> {
    return this.send('PUT', `${config.apiBasePath}${path}`, options);
  }

  /** OPTIONS под /api/v1 — CORS preflight */
  preflight(path: string, options: RequestOptions = {}): Promise<ApiResponse> {
    return this.send('OPTIONS', `${config.apiBasePath}${path}`, options);
  }

  /** GET от корня backend: /health, /v3/api-docs, /login, /oauth2/... */
  rootGet(path: string, options: RequestOptions = {}): Promise<ApiResponse> {
    return this.send('GET', path, options);
  }

  /**
   * CSRF-токен и имя заголовка из JSON.
   * Cookie XSRF-TOKEN при этом остаётся в cookie-jar клиента — без неё токен не пройдёт.
   */
  async csrf(): Promise<{ token: string; headerName: string }> {
    const res = await this.get('/auth/csrf');
    const body = res.data;

    if (res.status !== 200 || typeof body !== 'object' || body === null) {
      throw new Error(`[api] GET /api/v1/auth/csrf вернул ${res.status}: ${JSON.stringify(body)}`);
    }

    const { token, header_name: headerName } = body as { token?: unknown; header_name?: unknown };
    if (typeof token !== 'string' || !token || typeof headerName !== 'string' || !headerName) {
      throw new Error(`[api] неожиданный ответ /api/v1/auth/csrf: ${JSON.stringify(body)}`);
    }

    return { token, headerName };
  }

  private async send(method: string, path: string, options: RequestOptions): Promise<ApiResponse> {
    const url = `${this.origin}${path}`;
    let response: APIResponse;

    try {
      response = await this.context.fetch(url, {
        method,
        headers: options.headers,
        data: options.data,
        maxRedirects: options.maxRedirects,
        failOnStatusCode: false,
      });
    } catch (error) {
      const reason = error instanceof Error ? error.message : String(error);
      throw new Error(
        `[api] ${method} ${url} не выполнен: backend недоступен по ${this.origin}. ` +
        `Запустите backend (npm run backend:up) и проверьте API_URL в tests/.env. ` +
        `Исходная ошибка: ${reason}`,
      );
    }

    const text = await response.text();
    const headers = response.headers();
    const contentType = headers['content-type'] ?? '';

    let data: unknown;
    if (!text) {
      data = undefined;
    } else if (contentType.includes('json')) {
      try {
        data = JSON.parse(text);
      } catch {
        // Явная ошибка контракта вместо TypeError в ассерте: видно, что именно ответил backend
        throw new Error(
          `[api] ${method} ${url}: Content-Type ${contentType}, но тело не является JSON. ` +
          `Тело ответа (первые 500 символов): ${text.slice(0, 500)}`,
        );
      }
    } else {
      data = text;
    }

    return {
      status: response.status(),
      data,
      headers,
      contentType,
      setCookies: response.headersArray()
        .filter((header) => header.name.toLowerCase() === 'set-cookie')
        .map((header) => parseSetCookie(header.value)),
    };
  }
}
