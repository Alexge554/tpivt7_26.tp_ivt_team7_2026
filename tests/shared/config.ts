import 'dotenv/config';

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

export const config = {
  baseUrl: env('BASE_URL', 'http://localhost:3000'),
  apiUrl: env('API_URL', 'http://localhost:3000/api'),

  // true, когда эндпоинты готовы: включает тесты, зависящие от бэкенда.
  // В CI флаг должен выставляться явно, иначе бэкенд-зависимые тесты
  // молча пропускаются и приводят к ложной зеленоте.
  backendReady: env('BACKEND_READY', 'false') === 'true',

  // TODO: уточнить у аналитика (у GitHub логин не длиннее 39 символов)
  limits: {
    login: limit('LOGIN_MIN', 'LOGIN_MAX', 1, 39),
    password: limit('PASSWORD_MIN', 'PASSWORD_MAX', 8, 64),
  },
} as const;