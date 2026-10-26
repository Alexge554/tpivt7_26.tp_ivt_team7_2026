import { config } from './config';

export interface Credentials {
  login: string;
  password: string;
}

export interface RegisterPayload extends Credentials {
  passwordConfirm: string;
}

// Данные из тест-кейсов
export const VALID_PASSWORD = 'ValidPass123!';
export const DIFFERENT_PASSWORD = 'DifferentPass456!';

// Логины с нарушением формата GitHub (TC-REG-06…09). TODO: подтвердить правила у аналитика
export const INVALID_LOGINS = [
  { itName: 'TC-REG-06: недопустимые символы в логине', login: 'user@name!' },
  { itName: 'TC-REG-07: логин начинается с дефиса', login: '-newuser' },
  { itName: 'TC-REG-08: логин заканчивается дефисом', login: 'newuser-' },
  { itName: 'TC-REG-09: два дефиса подряд', login: 'new--user' },
];

let counter = 0;

/**
 * Уникальный логин длиной не более maxLen (для длинных логинов).
 * Уникальность внутри прогона даёт счётчик + timestamp.
 * Для граничных тестов с короткой длиной используется loginOfLength + UserFactory.remove:
 * уникальность 1-символьного логина в принципе не гарантируется.
 */
export function uniqueLogin(prefix = "autotest", maxLen = config.limits.login.max): string {
  counter += 1;
  const head = prefix.slice(0, Math.max(maxLen - 4, 0));
  return (head + counter.toString(36) + Date.now().toString(36)).slice(0, maxLen);
}

export function loginOfLength(length: number): string {
  return "a".repeat(Math.max(length, 0));
}

/**
 * Пароль заданной длины с заглавной, строчной, цифрой и спецсимволом.
 * TODO: сверить с реальными требованиями к паролю.
 */
export function passwordOfLength(length: number): string {
  const base = "Aa1!";
  if (length <= 0) return "";
  if (length <= base.length) return base.slice(0, length);
  return base + "a".repeat(length - base.length);
}

export function buildRegisterPayload(overrides: Partial<RegisterPayload> = {}): RegisterPayload {
  const password = overrides.password ?? VALID_PASSWORD;
  return {
    login: uniqueLogin(),
    password,
    passwordConfirm: overrides.passwordConfirm ?? password,
    ...overrides,
  };
}

// ---------- Авторизация ----------

export interface LoginPayload {
  login: string;
  password: string;
}

export function buildLoginPayload(overrides: Partial<LoginPayload> = {}): LoginPayload {
  return {
    login: overrides.login ?? uniqueLogin(),
    password: overrides.password ?? VALID_PASSWORD,
  };
}