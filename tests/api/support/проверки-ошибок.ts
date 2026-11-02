import { expect } from '@playwright/test';
import type { ApiResponse, SetCookie } from '../clients/клиент-api';

/** Единый формат отказов Spring Security (core: ApiSecurityExceptionHandler). */
export const AUTH_REQUIRED = {
  status: 401,
  code: 'auth_required',
  message: 'Для выполнения действия необходимо войти',
} as const;

export const FORBIDDEN = {
  status: 403,
  code: 'forbidden',
  message: 'Действие запрещено',
} as const;

export type SecurityError = typeof AUTH_REQUIRED | typeof FORBIDDEN;

export function expectSecurityError(res: ApiResponse, expected: SecurityError): void {
  expect(res.status, `тело ответа: ${JSON.stringify(res.data)}`).toBe(expected.status);
  expect(res.contentType, 'отказы security должны быть JSON-ом').toContain('application/json');
  // toMatchObject: формат из core/docs/api.md обязателен, но безобидное служебное поле
  // верхнего уровня (traceId/timestamp) не должно давать ложный красный
  expect(res.data, 'формат ошибки описан в core/docs/api.md').toMatchObject({
    error: {
      code: expected.code,
      message: expected.message,
      details: {},
    },
  });
}

/** Проверяет, что ответ — JSON-объект, и возвращает его: дальше не нужны слепые `as`. */
export function expectJsonObject(res: ApiResponse): Record<string, unknown> {
  expect(res.contentType, `тело ответа: ${JSON.stringify(res.data)}`).toContain('application/json');
  expect(typeof res.data, 'ожидался JSON-объект').toBe('object');
  expect(res.data, 'ожидался JSON-объект, а не null').not.toBeNull();
  expect(Array.isArray(res.data), 'ожидался JSON-объект, а не массив').toBe(false);

  return res.data as Record<string, unknown>;
}

/** Ответ не должен кэшироваться (допускаем дополнительные директивы рядом с no-store). */
export function expectNoStore(res: ApiResponse): void {
  expect(res.headers['cache-control'] ?? '', 'ответ нельзя кэшировать').toContain('no-store');
}

/** Cookie из Set-Cookie по имени; undefined, если backend её не прислал. */
export function findCookie(res: ApiResponse, name: string): SetCookie | undefined {
  return res.setCookies.find((cookie) => cookie.name === name);
}

/** Публичный /me возвращает гостевой профиль без ошибки авторизации. */
export function expectGuest(res: ApiResponse): void {
  expect(res.status).toBe(200);
  expect(expectJsonObject(res)).toEqual({ user: null });
  expectNoStore(res);
}

/** HTTP 200 сам по себе не подтверждает вход: у гостя статус такой же. */
export function expectAuthenticated(res: ApiResponse, user?: { id: string; login: string }): void {
  expect(res.status).toBe(200);
  expect(expectJsonObject(res)).toMatchObject({
    user: { id: user?.id ?? expect.any(String), login: user?.login ?? expect.any(String) },
  });
  expectNoStore(res);
}
